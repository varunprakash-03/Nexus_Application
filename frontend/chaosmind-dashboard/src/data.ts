export type AppInfo = {
  application: string;
  state: string;
  checked: string | null;
  signal: string | null;
};
export type Incident = {
  id: string;
  target: string;
  origin: "lab" | "development";
  firstFailure: string;
  detected: string;
  resolved: string | null;
  investigations?: string[];
};
export type Receipt = {
  id: string;
  saved_at: string;
  provenance: string;
  result: {
    model: string;
    provider: string;
    status: string;
    finding: string;
    tools: string[];
    input_tokens: number;
    output_tokens: number;
    requests: number;
    usage_complete: boolean;
  };
};
export type Report = {
  id: string;
  incident_id: string;
  detected: string;
  origin: Incident["origin"];
  saved_at: string;
  evidence: {
    target: string;
    baseline: Record<string, string>;
    current: Record<string, string>;
    warning?: boolean;
    span?: boolean;
    signal?: string;
  };
  assessment: string;
  next_check: string;
  reviews: Receipt[];
};
export type Snapshot = {
  application: string;
  apps: AppInfo[];
  incidents: Incident[];
  reports: Report[];
  probes: { target: string; state: string; checked: string | null }[];
  active: Incident[] | null;
  updated: string;
};
export const label = (key: string) =>
  (
    ({
      "nexus-health": "Nexus health",
      "object-storage": "Object storage",
      "backup-login": "Backup sign-in",
      "http-health": "HTTP health",
      lab: "Lab",
      development: "Development",
      external: "Java detector",
      operator: "Operator supplied",
      replay: "Replay",
      live: "Live",
      insufficient: "Insufficient evidence",
    }) as Record<string, string>
  )[key] || key.charAt(0).toUpperCase() + key.slice(1);
export const time = (stamp: string) =>
  new Date(stamp).toLocaleTimeString("en-GB");
export const date = (stamp: string) =>
  new Date(stamp).toLocaleDateString("en-GB", {
    day: "numeric",
    month: "short",
  });
export function duration(seconds: number) {
  const n = Math.round(seconds);
  return n < 60 ? n + "s" : Math.floor(n / 60) + "m " + (n % 60) + "s";
}
export const elapsed = (start: string, end: string) =>
  (Date.parse(end) - Date.parse(start)) / 1000;
export const tokens = (review: Receipt) =>
  review.result.input_tokens + review.result.output_tokens;
export function health(data: Snapshot) {
  const keys =
    data.application === "nexus"
      ? ["nexus-health", "object-storage", "backup-login"]
      : ["http-health"];
  return keys.map((target) => {
    const p = data.probes.find((x) => x.target === target);
    const state = !p
      ? "No data"
      : p.state === "paused"
        ? "Paused"
        : !p.checked
          ? "Unknown"
          : elapsed(p.checked, data.updated) > 20
            ? "Stale"
            : label(p.state.toLowerCase());
    return { target, state, checked: p?.checked };
  });
}
export function timeline(events: Incident[]) {
  const stamps = events.map((e) => Date.parse(e.detected));
  const first = Math.min(...stamps),
    last = Math.max(...stamps);
  const step =
    ([5, 10, 15, 30, 60, 180, 360, 720, 1440, 4320, 10080].find(
      (m) => (last - first) / 60000 <= m * 15,
    ) ?? Math.ceil((last - first) / 60000 / 15)) * 60000;
  const start = Math.floor(first / step) * step;
  const buckets = Array.from(
    { length: Math.max(6, Math.floor((last - start) / step) + 1) },
    (_, i) => ({
      stamp: new Date(start + i * step).toISOString(),
      lab: 0,
      development: 0,
    }),
  );
  for (const e of events)
    buckets[Math.floor((Date.parse(e.detected) - start) / step)][e.origin]++;
  return {
    buckets,
    step,
    peak: Math.max(2, ...buckets.map((b) => b.lab + b.development)),
  };
}
