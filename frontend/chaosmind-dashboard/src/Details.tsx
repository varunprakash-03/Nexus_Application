import { useRef, useEffect } from "react";
import { X } from "lucide-react";
import {
  label,
  time,
  date,
  type Incident,
  type Report,
  type Receipt,
} from "./data";
import { Status, short } from "./Status";
function Review({ row }: { row: Receipt }) {
  const r = row.result;
  return (
    <section className="review">
      <div className="row">
        <b>{r.model}</b>
        <Status value={label(r.status)} />
      </div>
      <p>
        {label(r.finding)} · {label(row.provenance)}
      </p>
      <code>{r.tools.join(" → ") || "No tool calls"}</code>
      <small>
        {r.input_tokens} input + {r.output_tokens} output · {r.requests} request
        {r.requests === 1 ? "" : "s"}
        {r.usage_complete ? "" : " · Partial usage"}
      </small>
    </section>
  );
}
function Evidence({ report: r }: { report: Report }) {
  const e = r.evidence;
  return (
    <div className="evidence">
      <h3>Investigation · {short(r.id)}</h3>
      <strong>{r.assessment}</strong>
      <p>{r.next_check}</p>
      <table>
        <thead>
          <tr>
            <th>Probe</th>
            <th>Before</th>
            <th>During</th>
          </tr>
        </thead>
        <tbody>
          {[
            ...new Set([...Object.keys(e.baseline), ...Object.keys(e.current)]),
          ].map((k) => (
            <tr key={k}>
              <td>{label(k)}</td>
              <td>{label(e.baseline[k] || "unknown")}</td>
              <td>
                <Status value={label(e.current[k] || "unknown")} />
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      {e.warning && <p>Loki · Object read warning recorded</p>}
      {e.span && <p>Tempo · HTTP 503 on the same trace</p>}
      {e.signal && <p>Last failed probe · {label(e.signal)}</p>}
      <h3>Model reviews ({r.reviews.length})</h3>
      {r.reviews.map((row) => (
        <Review row={row} key={row.id} />
      ))}
    </div>
  );
}
export function Details({
  event,
  reports,
  close,
}: {
  event: Incident;
  reports: Report[];
  close: () => void;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    dialog.current?.showModal();
  }, []);
  return (
    <dialog
      ref={dialog}
      onClose={close}
      onClick={(e) => {
        if (e.target === dialog.current) close();
      }}
      aria-label="Incident details"
    >
      <div className="sheet">
        <div className="row">
          <small>Incident · {short(event.id)}</small>
          <button aria-label="Close details" onClick={close}>
            <X />
          </button>
        </div>
        <h2>{label(event.target)}</h2>
        <p>
          {label(event.origin)} · {event.id}
        </p>
        <h3>Incident timeline</h3>
        {[
          ["First failure", event.firstFailure],
          ["Detected", event.detected],
          ["Resolved", event.resolved],
        ].map(([name, stamp]) => (
          <div className="moment" key={name}>
            {name}
            <b>{stamp ? date(stamp) + " · " + time(stamp) : "Unconfirmed"}</b>
          </div>
        ))}
        {reports.length ? (
          reports.map((r) => <Evidence key={r.id} report={r} />)
        ) : (
          <p>No saved investigation for this incident.</p>
        )}
      </div>
    </dialog>
  );
}
