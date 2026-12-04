// k6 load test for the browser flow: each virtual user signs in once, then searches for flights (60%)
// or books a seat (40%: open the booking form, then submit it), at a fixed arrival rate.
//
// Before running: start the stack (docker compose up -d) and add a flight with plenty of seats:
//   insert into flight (flight_number, operating_airlines, departure_city, arrival_city, date_of_departure,
//     estimated_departure_time, total_seats, seats_booked)
//   values ('LT1', 'Load Test Air', 'AUS', 'NYC', '2026-02-05', '2026-02-05 09:00:00', 1000000, 0);
// Then run k6 on the compose network, so the test talks to the app container directly:
//   docker run --rm --network flighbooker_default -e BASE_URL=http://app:8081/flightreservation \
//     -e FLIGHT_ID=1 -e RATE=20 -v "$PWD/loadtest:/scripts" grafana/k6:0.54.0 run /scripts/booking.js
//
// RATE is iterations per second (default 20; a booking iteration makes two requests) and DURATION the
// steady-state length (default 60s).
import http from 'k6/http';
import { check, fail } from 'k6';

const BASE = __ENV.BASE_URL || 'http://localhost:8081/flightreservation';
const FLIGHT_ID = __ENV.FLIGHT_ID || '1';
const RATE = Number(__ENV.RATE || 20);
const PASSWORD = 'load-test-password';
const SEARCH = 'GET /findFlights';
const FORM = 'GET /showCompleteReservation';
const BOOK = 'POST /completeReservation';

export const options = {
  scenarios: {
    mixed: {
      executor: 'constant-arrival-rate',
      rate: RATE,
      timeUnit: '1s',
      duration: __ENV.DURATION || '60s',
      preAllocatedVUs: 30,
      maxVUs: 200,
    },
  },
  // Thresholds on each request make k6 print per-request latency in the summary.
  thresholds: {
    http_req_failed: ['rate<0.01'],
    [`http_req_duration{name:${SEARCH}}`]: ['p(95)<1000'],
    [`http_req_duration{name:${FORM}}`]: ['p(95)<1000'],
    [`http_req_duration{name:${BOOK}}`]: ['p(95)<1000'],
  },
  summaryTrendStats: ['avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
  // Keep each virtual user's session cookie across iterations (k6 clears cookies per iteration by default).
  noCookiesReset: true,
};

const reported = {};

/** Logs the page a failed check got, once per check and virtual user, so a failing run explains itself. */
function explain(name, res, ok) {
  if (!ok && !reported[name]) {
    reported[name] = true;
    const title = (res.body || '').match(/<title>([^<]*)<\/title>/);
    console.warn(`${name} failed: status ${res.status}, url ${res.url}, title ${title ? title[1] : 'none'}`);
  }
  return ok;
}

function csrfFrom(res) {
  const token = res.html().find('input[name=_csrf]').attr('value');
  if (!token) fail(`no CSRF token on ${res.url}`);
  return token;
}

export function setup() {
  const email = `load-${Date.now()}@example.com`;
  const form = http.get(`${BASE}/showReg`, { tags: { name: 'setup' } });
  const res = http.post(`${BASE}/registerUser`,
    { firstName: 'Load', lastName: 'Test', email, password: PASSWORD, confirmPassword: PASSWORD, _csrf: csrfFrom(form) },
    { tags: { name: 'setup' } });
  if (res.status !== 200) fail(`registration failed: ${res.status}`);
  return { email };
}

let signedIn = false;

function signIn(email) {
  const page = http.get(`${BASE}/showLogin`, { tags: { name: 'sign in' } });
  const res = http.post(`${BASE}/login`, { email, password: PASSWORD, _csrf: csrfFrom(page) }, { tags: { name: 'sign in' } });
  if (!res.body.includes('<title>Find Flights</title>')) fail('sign in failed');
  signedIn = true;
}

export default function (data) {
  if (!signedIn) signIn(data.email);

  if (Math.random() < 0.6) {
    const res = http.get(`${BASE}/findFlights?from=AUS&to=NYC&departureDate=02-05-2026`, { tags: { name: SEARCH } });
    check(res, {
      'flights listed': (r) => explain('search', r, r.status === 200 && r.body.includes('Load Test Air')),
    });
    return;
  }

  const form = http.get(`${BASE}/showCompleteReservation?flightId=${FLIGHT_ID}`, { tags: { name: FORM } });
  const page = form.html();
  const res = http.post(`${BASE}/completeReservation`, {
    flightId: FLIGHT_ID,
    bookingToken: page.find('input[name=bookingToken]').attr('value'),
    passengerFirstName: 'Load',
    passengerLastName: `VU${__VU}`,
    passengerEmail: `vu${__VU}@example.com`,
    _csrf: csrfFrom(form),
  }, { tags: { name: BOOK } });
  check(res, {
    'booking confirmed': (r) => explain('booking', r, r.status === 200 && r.body.includes('Booking reference:')),
  });
}
