import { useEffect, useState, type FormEvent } from "react";
import { createRoot } from "react-dom/client";
import {
  ArrowRight,
  CalendarDays,
  Files,
  LogOut,
  UserRound,
  Eye,
  EyeOff,
} from "lucide-react";
import { api, type User } from "./api";
import Library from "./Library";
import TimeOff from "./TimeOff";
import "./style.css";

function Brand() {
  return (
    <strong className="brand">
      <svg width="34" height="34" viewBox="0 0 34 34" aria-hidden="true">
        <path fill="currentColor" d="M2 31V3h8l14 16V3h8v28h-8L10 15v16Z" />
        <path fill="#ff835a" d="M2 3h8l7 8-5 5z" />
      </svg>
      Nexus
    </strong>
  );
}
function SignIn({ done }: { done: () => Promise<void> }) {
  const [busy, setBusy] = useState(false),
    [error, setError] = useState(""),
    [show, toggle] = useState(false);
  async function login(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const values = new FormData(e.currentTarget);
    setBusy(true);
    setError("");
    try {
      await api(
        "login",
        new URLSearchParams({
          username: String(values.get("username")),
          password: String(values.get("password")),
        }),
      );
      await done();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className="login">
      <section className="poster">
        <Brand />
        <div>
          <small>EMPLOYEE PORTAL</small>
          <h1>
            Your work,
            <br />
            in one place.
          </h1>
        </div>
        <svg
          className="hills"
          viewBox="0 0 680 520"
          preserveAspectRatio="none"
          aria-hidden="true"
        >
          <circle cx="438" cy="202" r="116" fill="#ff8257" />
          <path d="M0 220 Q130 110 290 232 T680 192 V520H0" fill="#94bfa8" />
          <path d="M0 320 Q175 340 330 234 T680 131V520H0" fill="#337369" />
          <path d="M0 203 Q170 187 365 360 T680 354 V520H0" fill="#144c46" />
          <path d="M0 500 Q240 512 435 344 T680 269V520H0" fill="#092f30" />
          {Array.from({ length: 11 }, (_, i) => (
            <path
              key={i}
              transform={"translate(0 " + i * 13 + ")"}
              d="M-20 230 Q130 212 341 377"
              fill="none"
              stroke="#85b9a4"
              opacity=".5"
            />
          ))}
        </svg>
      </section>
      <section className="credentials">
        <form onSubmit={login}>
          <h2>Sign in</h2>
          <p>Use your Nexus employee account.</p>
          <label>
            Username
            <input name="username" autoComplete="username" required />
          </label>
          <label>
            Password
            <span className="password">
              <input
                name="password"
                type={show ? "text" : "password"}
                autoComplete="current-password"
                required
              />
              <button
                type="button"
                aria-label={show ? "Hide password" : "Show password"}
                onClick={() => toggle(!show)}
              >
                {show ? <EyeOff /> : <Eye />}
              </button>
            </span>
          </label>
          {error && <p role="alert">{error}</p>}
          <button className="primary" disabled={busy}>
            {busy ? "Signing in…" : "Sign in"}
            <ArrowRight />
          </button>
        </form>
      </section>
    </div>
  );
}
function App() {
  const [user, setUser] = useState<User | null>(),
    [tab, setTab] = useState("Documents"),
    [error, setError] = useState("");
  async function load() {
    setError("");
    try {
      setUser(await api<User>("me"));
    } catch (e) {
      if ((e as Error).message !== "Check your username and password.")
        setError("Unable to reach Nexus. Check the server and reload.");
      setUser(null);
    }
  }
  useEffect(() => {
    const expire = () => {
      setUser(null);
      setTab("Documents");
    };
    window.addEventListener("expired", expire);
    void load();
    return () => window.removeEventListener("expired", expire);
  }, []);
  if (user === undefined) return <main>Opening Nexus…</main>;
  if (!user)
    return (
      <>
        {error && <div role="alert">{error}</div>}
        <SignIn done={load} />
      </>
    );
  return (
    <>
      <header>
        <div className="bar">
          <Brand />
          <nav>
            {[
              ["Documents", Files],
              ["Time off", CalendarDays],
              ["My profile", UserRound],
            ].map(([label, Icon]) => (
              <button
                key={String(label)}
                aria-current={tab === label ? "page" : undefined}
                onClick={() => setTab(String(label))}
              >
                <Icon />
                {String(label)}
              </button>
            ))}
          </nav>
          <div className="account">
            <span className="avatar">
              {user.fullName
                .split(" ")
                .map((s) => s[0])
                .join("")}
            </span>
            <b>{user.fullName}</b>
            <button
              aria-label="Sign out"
              title="Sign out"
              onClick={async () => {
                try {
                  await api("logout", {});
                  setUser(null);
                  setTab("Documents");
                  setError("");
                } catch {
                  setError("Sign out failed. Try again.");
                }
              }}
            >
              <LogOut />
            </button>
          </div>
        </div>
      </header>
      <main>
        {error && <p role="alert">{error}</p>}
        {tab === "Documents" ? (
          <Library user={user} />
        ) : tab === "Time off" ? (
          <TimeOff user={user} />
        ) : (
          <>
            <h1>My profile</h1>
            <section className="panel profile">
              <h2>{user.fullName}</h2>
              <p>{user.title}</p>
              <dl>
                {Object.entries(user)
                  .filter(([k, v]) => v && !["fullName", "title"].includes(k))
                  .map(([k, v]) => (
                    <div key={k}>
                      <dt>{k}</dt>
                      <dd>{v}</dd>
                    </div>
                  ))}
              </dl>
            </section>
          </>
        )}
      </main>
    </>
  );
}
createRoot(document.getElementById("root")!).render(<App />);
