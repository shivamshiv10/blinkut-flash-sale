import http from "k6/http";
import { check, sleep } from "k6";
import { Counter, Rate } from "k6/metrics";

const BASE_URL = __ENV.BASE_URL || "https://8-231-122-220.nip.io";
const STORE_ID = __ENV.STORE_ID || "s1";
const PRODUCT_ID = __ENV.PRODUCT_ID || "p1";
const STOCK = Number(__ENV.STOCK || 20);
const VUS = Number(__ENV.VUS || 30);

const soldOut = new Counter("sold_out_409");
const reservedOk = new Counter("reserve_200");
const confirmedOk = new Counter("order_confirmed");
const unexpected = new Rate("unexpected_errors");

export const options = {
  scenarios: {
    flash: {
      executor: "per-vu-iterations",
      vus: VUS,
      iterations: 1,
      maxDuration: "2m",
    },
  },
  thresholds: {
    unexpected_errors: ["rate==0"],
    http_req_failed: ["rate<0.05"],
  },
};

function jsonHeaders(token, extra) {
  const headers = { "Content-Type": "application/json" };
  if (token) {
    headers.Authorization = `Bearer ${token}`;
  }
  return Object.assign(headers, extra || {});
}

export function setup() {
  const health = http.get(`${BASE_URL}/actuator/health`);
  if (health.status !== 200) {
    throw new Error(`Gateway health failed: ${health.status} ${health.body}`);
  }

  const setupRes = http.post(
    `${BASE_URL}/api/eval/setup`,
    JSON.stringify({
      store_id: STORE_ID,
      product_id: PRODUCT_ID,
      stock: STOCK,
      users: VUS,
    }),
    { headers: jsonHeaders() }
  );
  if (setupRes.status !== 200) {
    throw new Error(`Setup failed: ${setupRes.status} ${setupRes.body}`);
  }

  const body = setupRes.json();
  if (!body.users || body.users.length < VUS) {
    throw new Error("Setup did not return enough users");
  }

  return {
    tokens: body.users.map((user) => user.token),
    stock: STOCK,
  };
}

export default function (data) {
  const token = data.tokens[(__VU - 1) % data.tokens.length];

  const reserveRes = http.post(
    `${BASE_URL}/api/cart/reserve`,
    JSON.stringify({ store_id: STORE_ID, product_id: PRODUCT_ID, qty: 1 }),
    {
      headers: jsonHeaders(token),
      responseCallback: http.expectedStatuses(200, 409, 429),
    }
  );

  if (reserveRes.status === 409) {
    soldOut.add(1);
    unexpected.add(false);
    return;
  }
  if (reserveRes.status === 429) {
    unexpected.add(true);
    return;
  }
  if (reserveRes.status !== 200) {
    unexpected.add(true);
    return;
  }

  reservedOk.add(1);
  const reservationId = reserveRes.json("reservation_id");
  const checkoutRes = http.post(
    `${BASE_URL}/api/checkout`,
    JSON.stringify({ reservation_id: reservationId }),
    {
      headers: jsonHeaders(token, {
        "Idempotency-Key": `k6-${__VU}-${Date.now()}`,
        "X-Payment-Outcome": "SUCCESS",
      }),
    }
  );

  const checkoutOk = check(checkoutRes, {
    "checkout 200": (res) => res.status === 200,
  });
  if (!checkoutOk) {
    unexpected.add(true);
    return;
  }

  const orderId = checkoutRes.json("id");
  let status = checkoutRes.json("status");
  for (let i = 0; i < 15 && status !== "CONFIRMED"; i++) {
    sleep(0.4);
    const orderRes = http.get(`${BASE_URL}/api/orders/${orderId}`, {
      headers: jsonHeaders(token),
    });
    if (orderRes.status === 200) {
      status = orderRes.json("status");
    }
  }

  if (status === "CONFIRMED") {
    confirmedOk.add(1);
    unexpected.add(false);
  } else {
    unexpected.add(true);
  }
}

export function teardown(data) {
  sleep(2);
  const token = data.tokens[0];
  const catalogRes = http.get(`${BASE_URL}/api/stores/${STORE_ID}/products`, {
    headers: jsonHeaders(token),
  });
  if (catalogRes.status !== 200) {
    console.error(`Catalog check failed: ${catalogRes.status} ${catalogRes.body}`);
    return;
  }

  const products = catalogRes.json("products") || [];
  const product = products.find((item) => item.product_id === PRODUCT_ID);
  if (!product) {
    console.error("Catalog product missing after load test");
    return;
  }

  const available = Number(product.available);
  const reserved = Number(product.reserved);
  const confirmed = Number(product.confirmed_qty);
  const oversell = confirmed > data.stock || available < 0 ? 1 : 0;
  const balance = available + reserved + confirmed;

  console.log(
    JSON.stringify({
      store_id: STORE_ID,
      product_id: PRODUCT_ID,
      seed: data.stock,
      available,
      reserved,
      confirmed,
      balance,
      oversell,
    })
  );

  if (oversell !== 0 || balance !== data.stock) {
    throw new Error("Oversell invariant failed");
  }
}
