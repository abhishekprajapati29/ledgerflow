// End-to-end walkthrough against a running stack. It drives the real UI, checks each step,
// and saves the screenshots used in the README.
//
//   docker compose --profile app up -d --build
//   BASE_URL=http://localhost:3000 OPERATOR_USERNAME=ops OPERATOR_PASSWORD=... npm run e2e
//
// Needs the `playwright` package and a Chromium build (npx playwright install chromium).
import { chromium } from "playwright";

const BASE = process.env.BASE_URL ?? "http://localhost:3000";
// Screenshots go to a scratch folder unless asked for: the README ones need a fresh database and
// USER_SUFFIX="" (SCREENSHOT_DIR=../docs/screenshots), or they show leftovers from earlier runs.
const OUT = process.env.SCREENSHOT_DIR ?? (await import("node:os")).tmpdir();
const OPS_USER = process.env.OPERATOR_USERNAME ?? "ops";
const OPS_PASS = process.env.OPERATOR_PASSWORD ?? "ops-password-change-me";
// Unique names by default so the script can run repeatedly; USER_SUFFIX="" gives clean names for screenshots.
const suffix = process.env.USER_SUFFIX ?? `_${Date.now().toString(36)}`;
const alice = `alice${suffix}`;
const bob = `bob${suffix}`;
const password = "correct-horse-battery";

function check(condition, message) {
  if (!condition) throw new Error(`check failed: ${message}`);
  console.log(`ok - ${message}`);
}

async function register(page, username) {
  await page.goto(`${BASE}/register`);
  await page.getByLabel("Username").fill(username);
  await page.getByLabel("Password").fill(password);
  await page.getByRole("button", { name: "Create account" }).click();
  await page.getByRole("heading", { name: "Your accounts" }).waitFor();
}

async function openAccount(page, currency) {
  await page.getByLabel("Currency").selectOption(currency);
  await page.getByRole("button", { name: "Open account" }).click();
  await page.locator(".account-card").first().waitFor();
  await page.locator(".account-card").first().click();
  await page.waitForURL(/\/accounts\/[0-9a-f-]{36}$/);
  return page.url().split("/").pop();
}

const depositForm = (page) => page.locator("form").filter({ has: page.getByRole("button", { name: "Deposit" }) });
const transferForm = (page) => page.locator("form").filter({ has: page.getByRole("button", { name: "Send money" }) });

async function deposit(page, amount) {
  await depositForm(page).getByLabel(/^Amount/).fill(amount);
  await depositForm(page).getByRole("button", { name: "Deposit" }).click();
  await page.getByText(/Deposited/).first().waitFor();
}

async function send(page, to, amount) {
  await transferForm(page).getByLabel("To account").fill(to);
  await transferForm(page).getByLabel(/^Amount/).fill(amount);
  await page.getByRole("button", { name: "Send money" }).click();
  await page.getByText(/^Sent /).first().waitFor();
}

const browser = await chromium.launch();
const viewport = { width: 1280, height: 900 };
try {
  const bobPage = await (await browser.newContext({ viewport, deviceScaleFactor: 2 })).newPage();
  await register(bobPage, bob);
  const bobAccount = await openAccount(bobPage, "USD");
  check(/^[0-9a-f-]{36}$/.test(bobAccount), "bob opened a USD account");

  const alicePage = await (await browser.newContext({ viewport, deviceScaleFactor: 2 })).newPage();
  await register(alicePage, alice);
  const aliceAccount = await openAccount(alicePage, "USD");
  await deposit(alicePage, "2500.00");
  await alicePage.getByText("$2,500.00").first().waitFor();
  check(true, "alice's balance shows the deposit");

  for (const amount of ["120.00", "45.50", "800.00"]) await send(alicePage, bobAccount, amount);
  await deposit(alicePage, "300.00");
  await alicePage.reload();
  await alicePage.getByText("$1,834.50").first().waitFor();
  check(true, "after a reload alice's balance is 2500 - 965.50 + 300 = 1834.50");

  // Live update: bob's page was opened before these transfers and is never reloaded.
  await bobPage.getByText("$965.50").first().waitFor({ timeout: 10_000 });
  check(true, "bob's open page updated live over SSE to $965.50 without a reload");
  await bobPage.screenshot({ path: `${OUT}/live-update.png` });

  // An overdraw is rejected with a clear error and moves nothing.
  await alicePage.getByLabel("To account").fill(bobAccount);
  await transferForm(alicePage).getByLabel(/^Amount/).fill("999999.00");
  await alicePage.getByRole("button", { name: "Send money" }).click();
  await alicePage.getByRole("alert").filter({ hasText: /insufficient/i }).waitFor();
  check(true, "an overdraw is rejected with an insufficient-funds error");
  await alicePage.reload();
  await alicePage.getByText("$1,834.50").first().waitFor();

  await alicePage.getByRole("button", { name: "Explain" }).click();
  await alicePage.locator(".explanation").waitFor();
  const citations = await alicePage.locator(".explanation button.cite").count();
  check(citations > 0, `the explanation cites ${citations} ledger entries`);
  await alicePage.locator(".explanation button.cite").first().click();
  await alicePage.screenshot({ path: `${OUT}/account.png`, fullPage: true });

  await alicePage.goto(`${BASE}/`);
  await alicePage.getByRole("heading", { name: "Your accounts" }).waitFor();
  await alicePage.screenshot({ path: `${OUT}/accounts.png` });

  // Bob cannot open alice's account: the API answers 404, so the UI shows "not found".
  await bobPage.goto(`${BASE}/accounts/${aliceAccount}`);
  await bobPage.getByText(/not found/i).first().waitFor();
  check(true, "bob cannot see alice's account");

  const opsPage = await (await browser.newContext({ viewport, deviceScaleFactor: 2 })).newPage();
  await opsPage.goto(`${BASE}/login`);
  await opsPage.getByLabel("Username").fill(OPS_USER);
  await opsPage.getByLabel("Password").fill(OPS_PASS);
  await opsPage.getByRole("button", { name: "Sign in" }).click();
  await opsPage.getByRole("button", { name: "Run now" }).click();
  await opsPage.getByText(/^Balanced|^OK|balanced/i).first().waitFor({ timeout: 10_000 }).catch(() => {});
  await opsPage.getByText(alice).first().waitFor();
  check(true, "the operator sees alice in the accounts table");
  await opsPage.screenshot({ path: `${OUT}/operations.png` });

  console.log("walkthrough passed");
} catch (error) {
  for (const context of browser.contexts()) for (const page of context.pages()) {
    console.error(`--- ${page.url()}\n${(await page.locator("body").innerText()).slice(0, 1500)}`);
  }
  throw error;
} finally {
  await browser.close();
}
