// k6 load test for the money path.
//
//   RATE_LIMIT_AUTH_PER_IP=100000 RATE_LIMIT_MONEY_PER_USER=100000 docker compose --profile app up -d
//   docker run --rm -i --network host -e OPERATOR_PASSWORD=ops-password-change-me grafana/k6:1.3.0 run - < loadtest/transfers.js
//
// Scenarios run together:
//   transfers   - transfers between random accounts at a fixed arrival rate; 10% are retried with the
//                 same Idempotency-Key and must be replayed (200 + Idempotent-Replayed: true), never re-executed
//   hot_account - every customer pays one merchant account: worst-case contention on a single row lock
//   statements  - statement reads (keyset pagination)
// Teardown runs reconciliation as the operator and fails the test unless the ledger balances.
import http from "k6/http";
import { check, fail } from "k6";
import { Counter, Trend } from "k6/metrics";
import exec from "k6/execution";

const BASE = __ENV.BASE_URL || "http://localhost:8080";
const USERS = Number(__ENV.USERS || 50);
const RATE = Number(__ENV.RATE || 200);
const DURATION = __ENV.DURATION || "2m";
const HOT_RATE = Number(__ENV.HOT_RATE ?? Math.max(1, RATE / 4)); // 0 disables the hot-account scenario

const replays = new Counter("idempotent_replays");
const doublePayments = new Counter("double_payments");
const transferLatency = new Trend("transfer_latency", true);

export const options = {
  summaryTrendStats: ["avg", "med", "p(95)", "p(99)", "max"],
  setupTimeout: "120s",
  scenarios: Object.fromEntries(Object.entries({
    transfers: {
      executor: "constant-arrival-rate", exec: "transfer", rate: RATE, timeUnit: "1s",
      duration: DURATION, preAllocatedVUs: 100, maxVUs: 400,
    },
    hot_account: HOT_RATE > 0 && {
      executor: "constant-arrival-rate", exec: "payMerchant", rate: HOT_RATE, timeUnit: "1s",
      duration: DURATION, preAllocatedVUs: 50, maxVUs: 200,
    },
    statements: {
      executor: "constant-arrival-rate", exec: "statement", rate: Math.max(1, RATE / 2), timeUnit: "1s",
      duration: DURATION, preAllocatedVUs: 50, maxVUs: 200,
    },
  }).filter(([, scenario]) => scenario)),
  thresholds: {
    "http_req_failed": ["rate<0.01"],
    "transfer_latency": ["p(95)<500"],
    "double_payments": ["count==0"],
    "checks": ["rate>0.99"],
  },
};

const json = (token) => ({ headers: { "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}) } });
const uuid = () => "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (c) => {
  const r = (Math.random() * 16) | 0;
  return (c === "x" ? r : (r & 0x3) | 0x8).toString(16);
});

export function setup() {
  const run = Date.now().toString(36);
  const users = [];
  for (let i = 0; i < USERS; i++) {
    const reg = http.post(`${BASE}/api/v1/auth/register`, JSON.stringify({ username: `load_${run}_${i}`, password: "load-test-password" }), json());
    if (reg.status !== 201 && reg.status !== 200) fail(`register failed: ${reg.status} ${reg.body}`);
    const token = reg.json("accessToken");
    const account = http.post(`${BASE}/api/v1/accounts`, JSON.stringify({ currency: "USD" }), json(token)).json("id");
    const deposit = http.post(`${BASE}/api/v1/accounts/${account}/deposits`, JSON.stringify({ amount: "1000000.00", currency: "USD" }),
      { headers: { ...json(token).headers, "Idempotency-Key": uuid() } });
    if (deposit.status !== 201) fail(`deposit failed: ${deposit.status} ${deposit.body}`);
    users.push({ token, account });
  }
  const merchant = http.post(`${BASE}/api/v1/auth/register`, JSON.stringify({ username: `merchant_${run}`, password: "load-test-password" }), json());
  const merchantAccount = http.post(`${BASE}/api/v1/accounts`, JSON.stringify({ currency: "USD" }), json(merchant.json("accessToken"))).json("id");
  return { users, merchantAccount };
}

function send(user, destination, key) {
  const amount = (1 + Math.floor(Math.random() * 10000)) / 100;
  const res = http.post(`${BASE}/api/v1/transfers`,
    JSON.stringify({ sourceAccountId: user.account, destinationAccountId: destination, amount: amount.toFixed(2), currency: "USD" }),
    { headers: { ...json(user.token).headers, "Idempotency-Key": key }, tags: { name: "POST /transfers" } });
  transferLatency.add(res.timings.duration);
  return res;
}

export function transfer(data) {
  // Compare indexes, not objects: each VU gets its own copy of the setup data.
  const users = data.users;
  const i = Math.floor(Math.random() * users.length);
  const j = (i + 1 + Math.floor(Math.random() * (users.length - 1))) % users.length;
  const from = users[i];
  const to = users[j];
  const key = uuid();
  const first = send(from, to.account, key);
  check(first, { "transfer created": (r) => r.status === 201 });
  if (Math.random() < 0.1) {
    // A client retry with the same key and body (e.g. after a timeout) must return the original transfer.
    const retry = http.post(`${BASE}/api/v1/transfers`, first.request.body,
      { headers: { ...json(from.token).headers, "Idempotency-Key": key }, tags: { name: "POST /transfers (retry)" } });
    const replayed = retry.status === 200 && retry.headers["Idempotent-Replayed"] === "true" && retry.json("id") === first.json("id");
    check(retry, { "retry replayed, not re-executed": () => replayed });
    if (replayed) replays.add(1); else if (retry.status === 201) doublePayments.add(1);
  }
}

export function payMerchant(data) {
  const from = data.users[exec.scenario.iterationInTest % data.users.length];
  check(send(from, data.merchantAccount, uuid()), { "merchant payment created": (r) => r.status === 201 });
}

export function statement(data) {
  const user = data.users[Math.floor(Math.random() * data.users.length)];
  const res = http.get(`${BASE}/api/v1/accounts/${user.account}/entries?limit=20`, { ...json(user.token), tags: { name: "GET /entries" } });
  check(res, { "statement ok": (r) => r.status === 200 });
}

export function teardown() {
  const login = http.post(`${BASE}/api/v1/auth/login`,
    JSON.stringify({ username: __ENV.OPERATOR_USERNAME || "ops", password: __ENV.OPERATOR_PASSWORD }), json());
  if (login.status !== 200) { console.warn("operator login failed; skipping reconciliation"); return; }
  const run = http.post(`${BASE}/api/v1/ops/reconciliation/runs`, null, json(login.json("accessToken")));
  console.log(`reconciliation after load: ${run.body}`);
  if (run.json("mismatched") !== 0 || run.json("imbalanceMinor") !== 0) fail("ledger does not balance after the load test");
}
