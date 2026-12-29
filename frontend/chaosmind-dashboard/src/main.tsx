import { createRoot } from "react-dom/client";
import { useEffect, useState } from "react";
import {
  Layers,
  LayoutDashboard,
  TriangleAlert,
  ScanSearch,
  Boxes,
  RefreshCw,
  ChevronRight,
  ChevronDown,
  ArrowRight,
  ArrowUpRight,
  Clock3,
  Search,
  Database,
  Server,
  LockKeyhole,
  Menu,
  Pause,
  Play,
  BrainCircuit,
  PlugZap,
  Radio,
  Workflow,
  SlidersHorizontal,
  CalendarDays,
  ExternalLink,
} from "lucide-react";
import {
  label,
  time,
  date,
  duration,
  elapsed,
  tokens,
  health,
  timeline,
  type Incident,
  type Snapshot,
} from "./data";
import { Details } from "./Details";
import { Status, short } from "./Status";
import "./style.css";

const pages = [
  "Overview",
  "Incidents",
  "Investigations",
  "AI activity",
  "Applications",
] as const;
type Page = (typeof pages)[number];
const icons = [LayoutDashboard, TriangleAlert, ScanSearch, BrainCircuit, Boxes];
function Health({ data }: { data: Snapshot }) {
  return (
    <div className="checks">
      {health(data).map(({ target, state, checked }) => {
        const Icon =
          target === "object-storage"
            ? Database
            : target === "backup-login"
              ? LockKeyhole
              : Server;
        return (
          <div className="check" key={target}>
            <Icon size={18} />
            <div>
              <b>{label(target)}</b>
              <small>
                {checked ? "Checked " + time(checked) : "No recent reading"}
              </small>
            </div>
            <Status value={state} />
          </div>
        );
      })}
    </div>
  );
}
function Chart({ events }: { events: Incident[] }) {
  const [focus, setFocus] = useState<number | null>(null);
  if (!events.length)
    return <div className="empty">No incidents in this selection.</div>;
  const { buckets, step, peak } = timeline(events);
  const current = focus === null ? null : buckets[focus];
  const tick = (d: string) =>
    step >= 86400000 ? date(d) : time(d).slice(0, 5);
  return (
    <div className="chart">
      <div className="legend">
        <span>
          <i />
          Lab
        </span>
        <span>
          <i />
          Development
        </span>
        <small>
          {current
            ? tick(current.stamp) +
              " · " +
              current.lab +
              " lab, " +
              current.development +
              " dev"
            : step / 60000 + " min intervals"}
        </small>
      </div>
      <div className="plot">
        {(peak <= 4
          ? Array.from({ length: peak + 1 }, (_, i) => i)
          : [0, Math.ceil(peak / 2), peak]
        ).map((n) => (
          <div
            key={n}
            className="gridline"
            style={{ bottom: (n / peak) * 100 + "%" }}
          >
            <span>{n}</span>
          </div>
        ))}
        {buckets.map((b, i) => (
          <button
            key={b.stamp}
            className="bucket"
            aria-label={
              tick(b.stamp) +
              ", " +
              b.lab +
              " lab, " +
              b.development +
              " development"
            }
            onFocus={() => setFocus(i)}
            onBlur={() => setFocus(null)}
            onMouseEnter={() => setFocus(i)}
            onMouseLeave={() => setFocus(null)}
          >
            <span style={{ height: (b.lab / peak) * 100 + "%" }} />
            <span style={{ height: (b.development / peak) * 100 + "%" }} />
            {!(i % Math.ceil(buckets.length / 6)) && (
              <small>{tick(b.stamp)}</small>
            )}
          </button>
        ))}
      </div>
    </div>
  );
}
function Dashboard() {
  const [page, setPage] = useState<Page>("Overview"),
    [app, setApp] = useState("nexus"),
    [data, setData] = useState<Snapshot>(),
    [error, setError] = useState(false),
    [loading, setLoading] = useState(false),
    [refresh, update] = useState(0),
    [live, setLive] = useState(true),
    [menu, setMenu] = useState(false);
  const [query, search] = useState(""),
    [origin, filter] = useState("all"),
    [selected, select] = useState(""),
    [actionError, setActionError] = useState(""),
    [pending, setPending] = useState(false);
  useEffect(() => {
    const controller = new AbortController();
    let timer: number;
    async function load() {
      setLoading(true);
      try {
        const r = await fetch(
          "/api/overview?application=" + encodeURIComponent(app),
          { signal: controller.signal },
        );
        if (!r.ok) throw Error();
        const next: Snapshot = await r.json();
        if (next.application !== app) throw Error();
        if (!controller.signal.aborted) {
          setData(next);
          setError(false);
        }
      } catch {
        if (!controller.signal.aborted) setError(true);
      } finally {
        if (!controller.signal.aborted) {
          setLoading(false);
          if (live) timer = window.setTimeout(load, 10000);
        }
      }
    }
    load();
    return () => {
      controller.abort();
      clearTimeout(timer);
    };
  }, [app, live, refresh]);
  useEffect(() => {
    const close = (e: KeyboardEvent) => {
      if (e.key === "Escape") setMenu(false);
    };
    window.addEventListener("keydown", close);
    return () => window.removeEventListener("keydown", close);
  }, []);
  function go(next: Page) {
    setPage(next);
    setMenu(false);
    search("");
    select("");
    setActionError("");
    window.scrollTo(0, 0);
  }
  function change(name: string) {
    if (name !== app) setData(undefined);
    setError(false);
    setApp(name);
    update((n) => n + 1);
    filter("all");
    go("Overview");
  }
  async function control(name: string, action: string) {
    if (!window.confirm(label(action) + " checks for " + name + "?")) return;
    setPending(true);
    setActionError("");
    try {
      const r = await fetch(
        "/api/monitor/" + encodeURIComponent(name) + "/" + action,
        { method: "POST", headers: { "X-ChaosMind-Action": action } },
      );
      if (!r.ok) throw Error();
      update((n) => n + 1);
    } catch {
      setActionError(
        "Could not update monitoring. Refresh to check its current state.",
      );
    } finally {
      setPending(false);
    }
  }
  const matches = (x: { origin: string }) =>
    origin === "all" || origin === x.origin;
  const events = (data?.incidents || []).filter(matches),
    reports = (data?.reports || []).filter(matches);
  const reviews = reports
    .flatMap((r) => r.reviews.map((row) => ({ row, report: r })))
    .sort((a, b) => b.row.saved_at.localeCompare(a.row.saved_at));
  const total = reviews.reduce((sum, v) => sum + tokens(v.row), 0);
  const closed = events.filter((e) => e.resolved);
  const avg = closed.length
    ? duration(
        closed.reduce((n, e) => n + elapsed(e.detected, e.resolved!), 0) /
          closed.length,
      )
    : "—";
  const find = (...words: string[]) =>
    words.join(" ").toLowerCase().includes(query.trim().toLowerCase());
  const visible = events.filter((e) =>
    find(
      e.id,
      label(e.target),
      e.origin,
      e.resolved ? "resolved" : "unresolved",
    ),
  );
  const clicked = [...(data?.incidents || []), ...(data?.active || [])].find(
    (e) => e.id === selected,
  );
  const refreshButton = (
    <button
      title="Refresh data"
      aria-label="Refresh data"
      className="square"
      disabled={loading}
      onClick={() => update((n) => n + 1)}
    >
      <RefreshCw size={16} className={loading ? "spin" : ""} />
    </button>
  );
  function table(rows: Incident[]) {
    return rows.length ? (
      <div className="scroll">
        <table className="incidents">
          <thead>
            <tr>
              <th>Service</th>
              <th>Source</th>
              <th>Detected</th>
              <th>Duration</th>
              <th>Status</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {rows.map((e) => (
              <tr key={e.id} onClick={() => select(e.id)}>
                <td>
                  <button>
                    <span className="mini">
                      {e.target === "object-storage" ? (
                        <Database />
                      ) : (
                        <Server />
                      )}
                    </span>
                    {label(e.target)}
                  </button>
                </td>
                <td>{label(e.origin)}</td>
                <td>
                  {date(e.detected)}{" "}
                  <span className="digits">{time(e.detected)}</span>
                </td>
                <td>
                  {e.resolved ? duration(elapsed(e.detected, e.resolved)) : "—"}
                </td>
                <td>
                  <Status
                    value={
                      e.resolved
                        ? "Resolved"
                        : data?.active?.some((a) => a.id === e.id)
                          ? "Open"
                          : "Unconfirmed"
                    }
                  />
                </td>
                <td>
                  <ChevronRight size={16} />
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    ) : (
      <p className="empty">No incidents match this selection.</p>
    );
  }
  return (
    <>
      {menu && (
        <button
          className="overlay"
          aria-label="Dismiss navigation"
          onClick={() => setMenu(false)}
        />
      )}
      <aside className={menu ? "shown" : ""}>
        <div className="brand">
          <span>
            <Layers size={25} />
          </span>
          ChaosMind
        </div>
        <small>Workspace</small>
        <nav>
          {pages.map((name, i) => {
            const Icon = icons[i];
            return (
              <button
                aria-current={page === name ? "page" : undefined}
                key={name}
                onClick={() => go(name)}
              >
                <Icon />
                {name}
              </button>
            );
          })}
        </nav>
        <div className="sidebottom">
          <a
            href="http://127.0.0.1:18087/docs"
            target="_blank"
            rel="noreferrer"
          >
            <PlugZap />
            API docs
            <ExternalLink size={14} />
          </a>
          <div>
            <Radio />
            Local workspace
          </div>
        </div>
      </aside>
      <main>
        <header>
          <button
            className="mobile"
            aria-label="Open navigation"
            onClick={() => setMenu(true)}
          >
            <Menu />
          </button>
          <label className="chooser">
            <Boxes size={17} />
            <select
              aria-label="Application"
              value={app}
              onChange={(e) => change(e.target.value)}
            >
              {(data?.apps || [{ application: app }]).map((a) => (
                <option value={a.application} key={a.application}>
                  {label(a.application)}
                </option>
              ))}
            </select>
            <ChevronDown size={14} />
          </label>
          <span className="crumb">/</span>
          <span className="crumb">{page}</span>
          <div className="right">
            <small>{data ? "Updated " + time(data.updated) : ""}</small>
            <button
              title="Toggle automatic dashboard refresh"
              className="toggle"
              aria-pressed={live}
              onClick={() => setLive(!live)}
            >
              {live ? <Pause /> : <Play />}
              {live ? "Auto · 10s" : "Paused"}
            </button>
            {refreshButton}
          </div>
        </header>
        <div className="content">
          <div className="row heading">
            <h1>{page}</h1>
            {page !== "Applications" && (
              <label className="filter">
                <SlidersHorizontal size={15} />
                <select
                  aria-label="Archive source"
                  value={origin}
                  onChange={(e) => filter(e.target.value)}
                >
                  <option value="all">All sources</option>
                  <option value="lab">Lab only</option>
                  <option value="development">Development only</option>
                </select>
                <ChevronDown size={14} />
              </label>
            )}
          </div>
          {error && (
            <p role="alert">
              Archive unavailable. Check the investigator on port 18087 and
              refresh. {data && "Showing the last snapshot."}
            </p>
          )}
          {!data && !error && <p role="status">Loading {label(app)}…</p>}
          {data && (
            <>
              {(data.incidents.length >= 1000 ||
                data.reports.length >= 1000) && (
                <p>Showing up to 1,000 recent records per list.</p>
              )}
              {page === "Overview" && (
                <>
                  {!error && data.active === null && (
                    <p role="alert">
                      Live incidents unavailable. Archived events remain
                      visible.
                    </p>
                  )}
                  {!error &&
                    data.active?.map((e) => (
                      <button
                        className="alert"
                        key={e.id}
                        onClick={() => select(e.id)}
                      >
                        Open incident · {label(e.target)} <ArrowRight />
                      </button>
                    ))}
                  <div className="stats">
                    {[
                      {
                        title: "Incidents",
                        value: events.length,
                        icon: TriangleAlert,
                        detail: closed.length + " resolved",
                        page: "Incidents",
                      },
                      {
                        title: "Mean recovery",
                        value: avg,
                        icon: Clock3,
                        detail: "Detection to resolution",
                        page: "Incidents",
                      },
                      {
                        title: "Investigations",
                        value: reports.length,
                        icon: ScanSearch,
                        detail: reviews.length + " model reviews",
                        page: "Investigations",
                      },
                      {
                        title: "Model tokens",
                        value: total.toLocaleString(),
                        icon: BrainCircuit,
                        detail: reviews.some(
                          (v) => !v.row.result.usage_complete,
                        )
                          ? "Partial usage"
                          : reviews.reduce(
                              (sum, v) => sum + v.row.result.requests,
                              0,
                            ) + " API requests",
                        page: "AI activity",
                      },
                    ].map((m) => (
                      <button key={m.title} onClick={() => go(m.page as Page)}>
                        <span>
                          <m.icon />
                          {m.title}
                        </span>
                        <strong>{m.value}</strong>
                        <small>{m.detail}</small>
                      </button>
                    ))}
                  </div>
                  <div className="split">
                    <section>
                      <div className="row">
                        <h2>Incident activity</h2>
                        {events.length > 0 && (
                          <small>
                            <CalendarDays />
                            {date(events.at(-1)!.detected)}
                            {date(events[0].detected) !==
                            date(events.at(-1)!.detected)
                              ? " – " + date(events[0].detected)
                              : ""}
                          </small>
                        )}
                      </div>
                      <Chart events={events} />
                    </section>
                    <section>
                      <div className="row">
                        <h2>Service health</h2>
                        <button
                          className="link"
                          onClick={() => go("Applications")}
                        >
                          Manage <ArrowUpRight />
                        </button>
                      </div>
                      {error ? (
                        <p>Live readings unavailable</p>
                      ) : (
                        <Health data={data} />
                      )}
                    </section>
                  </div>
                  <section className="list">
                    <div className="row">
                      <h2>Recent incidents</h2>
                      <button className="link" onClick={() => go("Incidents")}>
                        View all <ArrowRight />
                      </button>
                    </div>
                    {table(events.slice(0, 5))}
                  </section>
                </>
              )}
              {page !== "Overview" && page !== "Applications" && (
                <label className="search">
                  <Search size={17} />
                  <input
                    aria-label={"Search " + page.toLowerCase()}
                    placeholder={"Search " + page.toLowerCase()}
                    value={query}
                    onChange={(e) => search(e.target.value)}
                  />
                </label>
              )}
              {page === "Incidents" && (
                <section className="list">{table(visible)}</section>
              )}
              {page === "Investigations" && (
                <section className="list">
                  {reports
                    .filter((r) =>
                      find(
                        r.assessment,
                        r.id,
                        r.incident_id,
                        label(r.evidence.target),
                      ),
                    )
                    .map((r) => (
                      <button
                        key={r.id}
                        className="item"
                        onClick={() => select(r.incident_id)}
                      >
                        <ScanSearch />
                        <div>
                          <b>{r.assessment}</b>
                          <small>
                            {date(r.detected)} · {time(r.detected)} ·{" "}
                            {label(r.origin)} · {short(r.id)}
                          </small>
                        </div>
                        <span>{r.reviews.length} reviews</span>
                        <ChevronRight />
                      </button>
                    ))}
                  <p className="empty">No matching investigations.</p>
                </section>
              )}
              {page === "AI activity" && (
                <>
                  <div className="summary">
                    <Workflow /> {total} recorded tokens · {reviews.length}{" "}
                    reviews ·{" "}
                    {reviews.reduce((n, x) => n + x.row.result.tools.length, 0)}{" "}
                    recorded tool calls
                  </div>
                  <section className="list">
                    {reviews
                      .filter(({ row }) =>
                        find(
                          row.result.model,
                          row.result.finding,
                          ...row.result.tools,
                          row.provenance,
                        ),
                      )
                      .map(({ row, report }) => (
                        <button
                          key={row.id}
                          className="item"
                          onClick={() => select(report.incident_id)}
                        >
                          <BrainCircuit />
                          <div>
                            <b>
                              {row.result.model} · {label(row.result.finding)}
                            </b>
                            <small>
                              {date(row.saved_at)} · {time(row.saved_at)} ·{" "}
                              {label(row.provenance)}
                            </small>
                            <code>
                              {row.result.tools.join(" → ") || "No tool calls"}
                            </code>
                          </div>
                          <span>{tokens(row)} tokens</span>
                          <ChevronRight />
                        </button>
                      ))}
                    <p className="empty">No matching provider reviews.</p>
                  </section>
                </>
              )}
              {page === "Applications" && (
                <>
                  {actionError && <p role="alert">{actionError}</p>}
                  <section className="list">
                    {data.apps.map((a) => (
                      <div className="item" key={a.application}>
                        <Boxes />
                        <div>
                          <b>{label(a.application)}</b>
                          <small>
                            {a.application === "nexus"
                              ? "Managed by the Nexus detector"
                              : a.checked
                                ? "Checked " + time(a.checked)
                                : "No recent check"}
                          </small>
                        </div>
                        <Status value={label(a.state)} />
                        {a.application !== "nexus" && (
                          <button
                            className="toggle"
                            disabled={pending || error}
                            onClick={() =>
                              control(
                                a.application,
                                a.state === "paused" ? "resume" : "pause",
                              )
                            }
                          >
                            {a.state === "paused" ? "Resume" : "Pause"}
                          </button>
                        )}
                        <button
                          className="link"
                          onClick={() => change(a.application)}
                        >
                          Open <ArrowRight />
                        </button>
                      </div>
                    ))}
                  </section>
                  <section className="help">
                    <h2>Register a local service</h2>
                    <p>
                      Use PowerShell at the project root. Replace the example
                      with your application name, port and health path.
                    </p>
                    <code>
                      .\investigator.ps1 -Action register -Application orders
                      -HealthPort 8050 -HealthPath /ready
                    </code>
                  </section>
                </>
              )}
              {clicked && (
                <Details
                  event={clicked}
                  reports={data.reports.filter(
                    (r) => r.incident_id === clicked.id,
                  )}
                  close={() => select("")}
                />
              )}
            </>
          )}
        </div>
      </main>
    </>
  );
}
createRoot(document.getElementById("root")!).render(<Dashboard />);
