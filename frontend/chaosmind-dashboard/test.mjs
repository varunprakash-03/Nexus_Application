import { chromium } from "@playwright/test";
import assert from "node:assert/strict";
import { mkdirSync } from "node:fs";
mkdirSync("test-results", { recursive: true });
const url = "http://127.0.0.1:18088";
const browser = await chromium.launch({ channel: "chrome" });
try {
  for (const width of [1440, 390]) {
    const page = await browser.newPage({
      viewport: { width, height: width === 390 ? 844 : 1000 },
    });
    const issues = [];
    page.on("pageerror", (e) => issues.push(e.name));
    page.setDefaultTimeout(5000);
    const response = await page.request.get(url + "/api/overview");
    assert.equal(response.status(), 200);
    const data = await response.json();
    await page.goto(url);
    await page.locator(".stats").waitFor();
    const screenshot = async (name) =>
      page.screenshot({
        path: "test-results/" + name + "-" + width + ".png",
        fullPage: true,
        animations: "disabled",
      });
    await screenshot("overview");
    assert.equal(
      await page.evaluate(
        () => document.documentElement.scrollWidth <= innerWidth,
      ),
      true,
    );
    const navigate = async (name) => {
      if (width === 390) await page.getByLabel("Open navigation").click();
      await page
        .locator("nav")
        .getByRole("button", { name, exact: true })
        .click();
    };
    const n = data.reports
      .flatMap((r) => r.reviews)
      .reduce(
        (total, r) => total + r.result.input_tokens + r.result.output_tokens,
        0,
      );
    assert.equal(
      await page.locator(".stats strong").last().innerText(),
      n.toLocaleString(),
    );
    await page.getByLabel("Archive source").selectOption("development");
    assert.equal(
      await page.locator(".stats strong").first().innerText(),
      String(data.incidents.filter((x) => x.origin === "development").length),
    );
    await page.getByLabel("Archive source").selectOption("all");
    await page.getByText("View all").click();
    await page.getByPlaceholder("Search incidents").fill("cannotmatch");
    await page.getByText("No incidents match this selection.").waitFor();
    await navigate("Investigations");
    if (data.reports.length) {
      await page.locator(".item").first().click();
      await page.getByText("Incident timeline").waitFor();
      await page.keyboard.press("Escape");
    }
    await navigate("AI activity");
    if (n) {
      await page.locator(".item").first().click();
      await page.locator(".review").first().waitFor();
      await screenshot("review");
      assert.equal(
        await page.evaluate(
          () =>
            document.querySelector("dialog").scrollWidth <=
            document.querySelector("dialog").clientWidth,
        ),
        true,
      );
      await page.getByLabel("Close details").click();
    }
    await navigate("Applications");
    await page.getByText("Managed by the Nexus detector").waitFor();
    await page
      .getByRole("button", { name: "Open", exact: true })
      .first()
      .click();
    await page.locator(".stats").waitFor();
    await page.getByRole("button", { name: "Auto · 10s" }).click();
    await page.getByRole("button", { name: "Paused" }).waitFor();
    assert.deepEqual(issues, []);
    console.log(
      width,
      data.incidents.length,
      "incidents",
      data.reports.length,
      "reports",
      n,
      "tokens",
    );
    await page.close();
  }
  const page = await browser.newPage();
  page.setDefaultTimeout(5000);
  let paused = false;
  const apps = [
    { application: "nexus", state: "external" },
    { application: "orders", state: "healthy" },
  ];
  await page.route("**/api/overview?*", (route) => {
    const application = new URL(route.request().url()).searchParams.get(
      "application",
    );
    apps[1].state = paused ? "paused" : "healthy";
    return route.fulfill({
      json: {
        application,
        apps,
        updated: new Date().toISOString(),
        active: [],
        reports: [],
        incidents: [],
        probes: [
          {
            target: "http-health",
            state: apps[1].state,
            checked: new Date().toISOString(),
          },
        ],
      },
    });
  });
  await page.route("**/api/monitor/**", (route) => {
    const action = route.request().url().split("/").at(-1);
    assert.equal(route.request().method(), "POST");
    assert.equal(route.request().headers()["x-chaosmind-action"], action);
    paused = action === "pause";
    return route.fulfill({ json: { enabled: !paused } });
  });
  page.on("dialog", (dialog) => dialog.accept());
  await page.goto(url);
  await page.getByLabel("Application", { exact: true }).selectOption("orders");
  await page.getByText("HTTP health").waitFor();
  await page.getByText("Manage").click();
  await page.getByRole("button", { name: "Pause", exact: true }).click();
  await page.getByRole("button", { name: "Resume", exact: true }).click();
  await page.getByRole("button", { name: "Pause", exact: true }).waitFor();
  assert.equal(paused, false);
  await page.route("**/api/overview?*", (route) =>
    route.fulfill({ status: 503 }),
  );
  await page.getByLabel("Refresh data").click();
  await page.getByRole("alert").waitFor();
  assert.ok(
    await page.getByRole("button", { name: "Pause", exact: true }).isDisabled(),
  );
  console.log(
    "Mocked application switching, controls and stale-data guard passed",
  );
} finally {
  await browser.close();
}
