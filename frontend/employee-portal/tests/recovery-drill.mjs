import assert from "node:assert/strict";

export async function recoveryDrill({ compose, endpoint, until, api, get, env, browser, output }) {
  const queue = "/api/backup/leave";
  const leave = "/api/leave";
  const day = new Date(Date.now() + 7 * 86400000).toISOString().slice(0, 10);
  const form = { starts: day, ends: day, reason: "Fictional vacation" };

  async function receiver() {
    const client = await api(endpoint("nexus", 18080));
    await until("recovery receiver", async () =>
      (await client.get("/api/recovery/ready")).status() === 204);
    return client;
  }

  async function backupPage() {
    const baseURL = endpoint("backup", 18083);
    const page = await browser.newPage({ baseURL });
    await until("backup login", async () => (await page.request.get("/login")).ok());
    await page.goto("/login");
    await page.fill('[name="username"]', "employee");
    await page.fill('[name="password"]', env.LAB_EMPLOYEE);
    await page.locator('button[type="submit"]').click();
    await page.locator("#request").waitFor();
    return page;
  }

  async function signIn(client, username, password) {
    const token = (await get(client, "/api/csrf")).token;
    const response = await client.post("/api/login", {
      headers: { "X-CSRF-TOKEN": token }, form: { username, password },
    });
    assert.equal(response.status(), 204);
  }

  compose("up", "-d", "--wait", "nexus", "backup");
  await receiver();
  const page = await backupPage();
  const manager = await api(endpoint("backup", 18083), "manager", env.LAB_MANAGER);
  assert.equal((await manager.get(queue)).status(), 403);
  assert.equal((await get(page.request, queue)).requests.length, 0);
  console.log("Stopping isolated Nexus and queueing a leave request");
  compose("stop", "-t", "10", "nexus");
  assert.equal(compose("ps", "--status", "running", "--services", "nexus"), "");
  for (const [field, value] of Object.entries(form)) {
    await page.locator('#request [name="' + field + '"]').fill(value);
  }
  await page.locator("#request button").click();
  await page.locator("#receipts summary").filter({ hasText: "Queued" }).click();
  const saved = await get(page.request, queue);
  assert.equal(saved.requests.length, 1);
  const id = saved.requests[0].id;
  const headers = { "Idempotency-Key": id, "X-CSRF-TOKEN": saved.token };
  assert.equal((await page.request.post(queue, { headers, data: form })).status(), 202);
  assert.equal((await page.request.post(queue, {
    headers, data: { ...form, reason: "Changed" },
  })).status(), 409);
  await page.screenshot({ path: output + "queued.png", fullPage: true });
  await page.close();

  console.log("Restarting isolated backup and checking the durable receipt");
  compose("restart", "-t", "10", "backup");
  const restored = await backupPage();
  const receipt = async () => {
    const { requests } = await get(restored.request, queue);
    assert.equal(requests.length, 1);
    assert.equal(requests[0].id, id);
    return requests[0];
  };
  assert.deepEqual(await receipt(), saved.requests[0]);
  console.log("Restoring isolated Nexus and waiting for automatic delivery");
  const start = performance.now();
  compose("start", "nexus");
  const employee = await receiver();
  const submitted = await until("submitted leave", async () => {
    const row = await receipt();
    assert.notEqual(row.status, "REVIEW", "Unexpected manual review");
    return row.status === "SUBMITTED" && row;
  });
  const restoreToReceiptMs = Math.round(performance.now() - start);
  assert.deepEqual(submitted.history.map(e => [e.attempt, e.status, e.detail]),
    [[0, "QUEUED", "SAVED"], [1, "SUBMITTED", "RECEIVED"]]);
  await restored.locator("#reload").click();
  await restored.locator("#receipts summary").filter({ hasText: "Submitted to Nexus" }).click();
  await restored.screenshot({ path: output + "submitted.png", fullPage: true });

  await signIn(employee, "employee", env.LAB_EMPLOYEE);
  const supervisor = await api(endpoint("nexus", 18080));
  await signIn(supervisor, "manager", env.LAB_MANAGER);
  // Simulate re-delivery after a lost acknowledgement using the same operation ID.
  const replay = await employee.post(leave, {
    headers: { "Idempotency-Key": id, "X-CSRF-TOKEN": (await get(employee, "/api/csrf")).token },
    data: form,
  });
  assert.equal(replay.status(), 201);
  assert.equal(await replay.json(), submitted.leaveId);
  for (const client of [employee, supervisor]) {
    const rows = await get(client, leave);
    assert.equal(rows.length, 1);
    const [row] = rows;
    assert.equal(row.id, submitted.leaveId);
    assert.equal(row.employee, "employee");
    assert.equal(row.status, "PENDING");
    for (const [field, value] of Object.entries(form)) assert.equal(row[field], value);
  }
  return { restoreToReceiptMs, survivedBackupRestart: true, repeatedKeyMatched: true,
    managerVisibleRequests: 1, status: submitted.status, leaveStatus: "PENDING" };
}
