import { useEffect, useRef, useState, type ReactNode } from "react";
import {
  Search,
  Download,
  FileText,
  Upload,
  Lock,
  Users,
  History,
  X,
  ChevronLeft,
  ChevronRight,
  RefreshCw,
} from "lucide-react";
import { api, useList, date, type User, type Doc } from "./api";

export function Modal({
  title,
  close,
  children,
}: {
  title: string;
  close: () => void;
  children: ReactNode;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    ref.current?.showModal();
  }, []);
  return (
    <dialog
      ref={ref}
      aria-label={title}
      onCancel={(e) => {
        e.preventDefault();
        close();
      }}
    >
      <div className="row">
        <h2>{title}</h2>
        <button aria-label="Close" onClick={close}>
          <X />
        </button>
      </div>
      {children}
    </dialog>
  );
}
function Pager({
  page,
  move,
  count,
}: {
  page: number;
  move: (n: number) => void;
  count: number;
}) {
  return page === 0 && count < 25 ? null : (
    <div className="pager">
      <button
        disabled={!page}
        aria-label="Previous page"
        onClick={() => move(page - 1)}
      >
        <ChevronLeft />
      </button>
      Page {page + 1}
      <button
        disabled={count < 25}
        aria-label="Next page"
        onClick={() => move(page + 1)}
      >
        <ChevronRight />
      </button>
    </div>
  );
}
function size(n: number) {
  return n < 1024
    ? n + " B"
    : n < 1048576
      ? Math.ceil(n / 1024) + " KB"
      : (n / 1048576).toFixed(1) + " MB";
}
function DownloadFile({ doc }: { doc: Doc }) {
  const [err, set] = useState(false);
  async function download() {
    set(false);
    try {
      const res = await fetch(
        "/api/documents/" + doc.id + "/versions/" + doc.version + "/download",
      );
      if (res.status === 401) window.dispatchEvent(new Event("expired"));
      if (!res.ok) throw Error();
      const link = document.createElement("a");
      link.href = URL.createObjectURL(await res.blob());
      link.download = doc.filename;
      link.click();
      setTimeout(() => URL.revokeObjectURL(link.href), 30000);
    } catch {
      set(true);
    }
  }
  return (
    <button
      aria-label={"Download " + doc.filename + " v" + doc.version}
      title="Download"
      onClick={download}
    >
      <Download />
      {err && <span role="alert">Retry</span>}
    </button>
  );
}
function Revisions({
  doc,
  close,
  append,
}: {
  doc: Doc;
  close: () => void;
  append?: () => void;
}) {
  const [page, move] = useState(0);
  const { items, error, refresh } = useList<Doc>(
    "documents/" + doc.id + "/versions?page=" + page,
  );
  return (
    <Modal title="Version history" close={close}>
      <p>
        {doc.filename} · {doc.ownerId} ·{" "}
        {doc.classification === "PRIVATE" ? "Private" : "Shared"}
      </p>
      {append && (
        <button className="primary" onClick={append}>
          <Upload />
          Upload revision
        </button>
      )}
      {error ? (
        <button onClick={refresh}>Retry loading history</button>
      ) : items ? (
        items.map((v) => (
          <div className="record row" key={v.version}>
            <div>
              <b>
                v{v.version} · {v.filename}
              </b>
              <p>
                {date(v.versionCreatedAt)} · {size(v.sizeBytes)}
              </p>
              <details>
                <summary>SHA-256</summary>
                <code>{v.checksum}</code>
              </details>
            </div>
            <DownloadFile doc={v} />
          </div>
        ))
      ) : (
        <p>Loading…</p>
      )}
      <Pager page={page} move={move} count={items?.length || 0} />
    </Modal>
  );
}
function UploadForm({
  parent,
  close,
  done,
}: {
  parent?: Doc;
  close: () => void;
  done: (v: Doc) => void;
}) {
  const [file, setFile] = useState<File>(),
    [visibility, setVisibility] = useState("PRIVATE"),
    [busy, setBusy] = useState(false),
    [error, setError] = useState("");
  const key = useRef(crypto.randomUUID());
  async function send() {
    if (!file || busy) return;
    if (
      !file.size ||
      file.size > 5242880 ||
      !/^[a-zA-Z0-9][a-zA-Z0-9._ -]{0,149}$/.test(file.name)
    ) {
      setError(
        "Choose a nonempty file up to 5 MiB. Start with a letter or digit and use only English letters, numbers, dots, spaces, underscores or hyphens.",
      );
      return;
    }
    const form = new FormData();
    form.set("file", file);
    setBusy(true);
    setError("");
    try {
      done(
        await api<Doc>(
          parent
            ? "documents/" + parent.id + "/versions"
            : "documents?visibility=" + visibility,
          form,
          key.current,
        ),
      );
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  }
  return (
    <Modal
      title={parent ? "Upload revision" : "Upload document"}
      close={() => {
        if (!busy) close();
      }}
    >
      {parent && (
        <p>
          New version of {parent.filename}. Access stays{" "}
          {parent.classification === "PRIVATE" ? "private" : "shared"}.
        </p>
      )}
      <label>
        File · up to 5 MiB
        <input
          disabled={busy}
          type="file"
          onChange={(e) => {
            key.current = crypto.randomUUID();
            setFile(e.target.files?.[0]);
            setError("");
          }}
        />
      </label>
      {!parent && (
        <label>
          Access
          <select
            disabled={busy}
            value={visibility}
            onChange={(e) => {
              key.current = crypto.randomUUID();
              setVisibility(e.target.value);
            }}
          >
            <option value="PRIVATE">Private · Only me</option>
            <option value="PUBLIC">Shared · All employees</option>
          </select>
        </label>
      )}
      {error && <p role="alert">{error}</p>}
      <button className="primary" disabled={busy || !file} onClick={send}>
        <Upload />
        {busy ? "Uploading…" : error ? "Retry upload" : "Upload"}
      </button>
    </Modal>
  );
}
export default function Library({ user }: { user: User }) {
  const [q, search] = useState(""),
    [mine, filter] = useState(false),
    [page, move] = useState(0),
    [selected, select] = useState<Doc>(),
    [upload, open] = useState(false),
    [message, say] = useState("");
  const { items, error, refresh } = useList<Doc>(
    "documents?page=" + page + "&mine=" + mine + "&q=" + encodeURIComponent(q),
  );
  function close() {
    select(undefined);
    open(false);
  }
  return (
    <>
      <div className="row">
        <h1>Documents</h1>
        <button className="primary" onClick={() => open(true)}>
          <Upload />
          Upload document
        </button>
      </div>
      <div className="tools">
        <div className="search">
          <Search />
          <input
            type="search"
            aria-label="Search documents"
            placeholder="Search by file name"
            maxLength={150}
            value={q}
            onChange={(e) => {
              search(e.target.value);
              move(0);
            }}
          />
        </div>
        <select
          aria-label="Filter documents"
          value={String(mine)}
          onChange={(e) => {
            filter(e.target.value === "true");
            move(0);
          }}
        >
          <option value="false">All documents</option>
          <option value="true">My documents</option>
        </select>
        <button aria-label="Refresh" onClick={refresh}>
          <RefreshCw />
        </button>
      </div>
      {message && <p role="status">{message}</p>}
      <section className="panel">
        {error ? (
          <p role="alert">
            {error} <button onClick={refresh}>Retry</button>
          </p>
        ) : !items ? (
          <p>Loading documents…</p>
        ) : !items.length ? (
          <p>
            {page || q
              ? "No matching files."
              : "No documents yet. Upload your first file."}
          </p>
        ) : (
          <>
            <div className="grid heading">
              <span>File name</span>
              <span>Access</span>
              <span>Updated</span>
              <span>Size</span>
              <span>Actions</span>
            </div>
            {items.map((d) => (
              <div className="grid" key={d.id}>
                <button className="filename" onClick={() => select(d)}>
                  <span className="icon">
                    <FileText />
                  </span>
                  <span>
                    {d.filename}
                    <small>
                      v{d.version} ·{" "}
                      {d.ownerId === user.username ? "You" : d.ownerId}
                    </small>
                  </span>
                </button>
                <span className="access">
                  {d.classification === "PRIVATE" ? (
                    <>
                      <Lock />
                      Private
                    </>
                  ) : (
                    <>
                      <Users />
                      Shared
                    </>
                  )}
                </span>
                <span>{date(d.versionCreatedAt)}</span>
                <span>{size(d.sizeBytes)}</span>
                <div className="actions">
                  <button
                    title="Version history"
                    aria-label={"History of " + d.filename}
                    onClick={() => select(d)}
                  >
                    <History />
                  </button>
                  <DownloadFile doc={d} />
                </div>
              </div>
            ))}
          </>
        )}
      </section>
      <Pager page={page} move={move} count={items?.length || 0} />
      {upload ? (
        <UploadForm
          parent={selected}
          close={close}
          done={(v) => {
            say(v.filename + " · Version " + v.version + " uploaded");
            close();
            search("");
            move(0);
            refresh();
          }}
        />
      ) : (
        selected && (
          <Revisions
            doc={selected}
            close={close}
            append={
              selected.ownerId === user.username ? () => open(true) : undefined
            }
          />
        )
      )}
    </>
  );
}
