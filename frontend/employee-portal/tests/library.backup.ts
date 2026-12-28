import { test, expect } from "@playwright/test";
import { readFile } from "node:fs/promises";

test("shared bytes cross stores and private files stay out", async ({page}, info) => {
  const password = process.env.CM_EMPLOYEE_PASSWORD!;
  await page.goto("/");
  await page.getByLabel("Username").fill("employee");
  await page.getByLabel("Password", {exact:true}).fill(password);
  await page.getByRole("button",{name:"Sign in"}).click();
  const prefix = "Handbook-" + Date.now();
  for (const visibility of ["PRIVATE", "PUBLIC"]) {
    await page.getByRole("button",{name:"Upload document"}).click();
    await page.locator("input[type=file]").setInputFiles({
      name: prefix + visibility + ".txt",
      mimeType:"text/plain", buffer:Buffer.from("Nexus handbook " + visibility),
    });
    await page.getByRole("combobox",{name:"Access"}).selectOption(visibility);
    await page.getByRole("button",{name:"Upload",exact:true}).click();
    await expect(page.getByRole("status")).toContainText(prefix + visibility);
  }
  await page.goto("http://127.0.0.1:18084/");
  await page.locator("input[name=username]").fill("employee");
  await page.locator("input[name=password]").fill(password);
  await page.locator("button[type=submit]").click();
  await page.getByRole("searchbox").fill(prefix);
  await expect(async()=>{
    await page.getByRole("button",{name:"Search"}).click();
    await expect(page.locator("article")).toContainText(prefix+"PUBLIC",{timeout:1000});
  }).toPass({timeout:12000});
  await expect(page.locator("article")).toHaveCount(1);
  const pending=page.waitForEvent("download");
  await page.getByRole("link",{name:"Download copy"}).click();
  expect(await readFile(await (await pending).path(),"utf8")).toBe("Nexus handbook PUBLIC");
  await page.setViewportSize({width:390,height:844});
  await page.screenshot({path:info.outputPath("library.png")});
});
