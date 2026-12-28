import { useState } from "react";
import { CalendarPlus } from "lucide-react";
import { api, useList, date, type Leave, type User } from "./api";
import { Modal } from "./Library";
export default function TimeOff({ user }: { user: User }) {
  const { items, error, refresh } = useList<Leave>("leave");
  const [open, show] = useState(false),
    [busy, setBusy] = useState(false),
    [problem, setProblem] = useState(""),
    [start, setStart] = useState("");
  const today = new Date().toISOString().slice(0, 10);
  async function submit(path: string, data: object) {
    setBusy(true);
    setProblem("");
    try {
      await api(path, data);
      show(false);
      refresh();
    } catch (e) {
      setProblem((e as Error).message);
    } finally {
      setBusy(false);
    }
  }
  return (
    <>
      <div className="row">
        <h1>Time off</h1>
        {user.manager && (
          <button
            className="primary"
            onClick={() => {
              setProblem("");
              setStart("");
              show(true);
            }}
          >
            <CalendarPlus />
            Request leave
          </button>
        )}
      </div>
      <p>{user.manager ? "Your leave requests" : "Team requests for review"}</p>
      {!open && problem && <p role="alert">{problem}</p>}
      <section className="panel">
        {error ? (
          <button onClick={refresh}>Retry loading requests</button>
        ) : !items ? (
          <p>Loading…</p>
        ) : !items.length ? (
          <p>No requests yet.</p>
        ) : (
          items.map((item) => (
            <article className="record row" key={item.id}>
              <div>
                <b>{item.name}</b>
                <p>
                  {date(item.starts)} – {date(item.ends)}
                </p>
                {item.reason}
              </div>
              <div className="actions">
                {item.status === "PENDING" &&
                item.employee !== user.username &&
                user.role === "MANAGER" ? (
                  ["Approve", "Reject"].map((label) => (
                    <button
                      key={label}
                      disabled={busy}
                      className={label === "Approve" ? "primary" : "secondary"}
                      onClick={() =>
                        submit("leave/" + item.id + "/decision", {
                          outcome:
                            label === "Approve" ? "APPROVED" : "REJECTED",
                        })
                      }
                    >
                      {label}
                    </button>
                  ))
                ) : (
                  <span className={item.status}>{item.status}</span>
                )}
              </div>
            </article>
          ))
        )}
      </section>
      {open && (
        <Modal
          title="Request leave"
          close={() => {
            if (!busy) show(false);
          }}
        >
          <form
            onSubmit={(e) => {
              e.preventDefault();
              void submit(
                "leave",
                Object.fromEntries(new FormData(e.currentTarget)),
              );
            }}
          >
            <label>
              First day
              <input
                required
                type="date"
                name="starts"
                min={today}
                value={start}
                onChange={(e) => setStart(e.target.value)}
              />
            </label>
            <label>
              Last day
              <input required type="date" name="ends" min={start || today} />
            </label>
            <label>
              Reason
              <textarea required name="reason" maxLength={300} />
            </label>
            {problem && <p role="alert">{problem}</p>}
            <button className="primary" disabled={busy}>
              Submit request
            </button>
          </form>
        </Modal>
      )}
    </>
  );
}
