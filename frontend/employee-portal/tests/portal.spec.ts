import { test, expect } from "@playwright/test";
test.use({ channel: "chrome", viewport: { width: 1280, height: 800 } });
test("employee and manager share only authorized work", async ({
  page,
}, info) => {
  const click = (name: string) =>
    page.getByRole("button", { name, exact: true }).click();
  const label = (name: string) => page.getByLabel(name, { exact: true });
  async function login(username: string) {
    await label("Username").fill(username);
    await label("Password").fill(
      process.env["CM_" + username.toUpperCase() + "_PASSWORD"]!,
    );
    await click("Sign in");
    await expect(
      page.getByRole("heading", { name: "Documents" }),
    ).toBeVisible();
  }
  async function view(name: string) {
    await expect
      .poll(() =>
        page.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
      )
      .toBeTruthy();
    await page.screenshot({ path: info.outputPath(name + ".png") });
  }
  await page.goto("/");
  await expect(label("Username")).toBeVisible();
  await view("sign-in");
  await login("employee");
  await expect(page.getByText("File name", { exact: true })).toBeVisible();
  await view("documents");
  const name = "Nexus-" + Date.now() + ".txt";
  await click("Upload document");
  const choose = async (text: string) =>
    page
      .locator("input[type=file]")
      .setInputFiles({
        name,
        mimeType: "text/plain",
        buffer: Buffer.from(text),
      });
  await choose("Fictional plan");
  await click("Upload");
  await expect(page.getByRole("status")).toContainText("Version 1");
  await label("Search documents").fill(name);
  await click("History of " + name);
  await click("Upload revision");
  await choose("Revised fictional plan");
  await click("Upload");
  await expect(page.getByRole("status")).toContainText("Version 2");
  await click("History of " + name);
  const pending = page.waitForEvent("download");
  await page
    .getByRole("dialog")
    .getByRole("button", { name: "Download " + name + " v1" })
    .click();
  expect((await pending).suggestedFilename()).toBe(name);
  await click("Close");
  await click("My profile");
  await expect(page.getByText("Operations Analyst")).toBeVisible();
  await page.setViewportSize({ width: 390, height: 844 });
  await click("Documents");
  await expect(page.getByText(name, { exact: false }).first()).toBeVisible();
  await view("phone");
  await click("Time off");
  await click("Request leave");
  const day = new Date(
    Date.now() + 86400000 * (1 + Math.floor(Math.random() * 500)),
  )
    .toISOString()
    .slice(0, 10);
  await label("First day").fill(day);
  await label("Last day").fill(day);
  await label("Reason").fill(name);
  await click("Submit request");
  await expect(
    page.getByRole("article").filter({ hasText: name }),
  ).toContainText("PENDING");
  await click("Sign out");
  await expect(label("Username")).toBeVisible();
  await view("mobile-login");
  await login("manager");
  await label("Search documents").fill(name);
  await expect(page.getByText("No matching files.")).toBeVisible();
  await click("Time off");
  const row = page.getByRole("article").filter({ hasText: name });
  await row.getByRole("button", { name: "Reject" }).click();
  await expect(row).toContainText("REJECTED");
  await view("review");
  await click("Sign out");
  await expect(label("Username")).toBeVisible();
});
