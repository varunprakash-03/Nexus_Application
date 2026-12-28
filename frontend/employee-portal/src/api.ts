import { useEffect, useState } from "react";
export type User = {
  username: string;
  fullName: string;
  title: string;
  role: string;
  department: string;
  manager: string | null;
};
export type Doc = {
  id: string;
  filename: string;
  version: number;
  versionCreatedAt: string;
  sizeBytes: number;
  ownerId: string;
  classification: string;
  accessCount: number;
  checksum: string;
};
export type Leave = {
  id: string;
  name: string;
  employee: string;
  starts: string;
  ends: string;
  status: string;
  reason: string;
};
export async function api<T>(
  path: string,
  data?: object,
  key?: string,
): Promise<T> {
  const headers: Record<string, string> = {};
  let body: BodyInit | undefined;
  if (data) {
    const token = await fetch("/api/csrf", { cache: "no-store" });
    if (!token.ok)
      throw Error("Could not verify your session. Reload this page.");
    headers["X-CSRF-TOKEN"] = (await token.json()).token;
    if (key) headers["Idempotency-Key"] = key;
    if (data instanceof FormData || data instanceof URLSearchParams)
      body = data;
    else {
      headers["Content-Type"] = "application/json";
      body = JSON.stringify(data);
    }
  }
  const response = await fetch("/api/" + path, {
    method: data ? "POST" : "GET",
    headers,
    body,
    cache: "no-store",
  });
  if (!response.ok) {
    if (response.status === 401 && path !== "login")
      window.dispatchEvent(new Event("expired"));
    const errors: Record<number, string> = {
      400: "Check your dates or file name and try again.",
      401: "Check your username and password.",
      403: "Permission denied. Sign in again if your session expired.",
      404: "This item is unavailable.",
      409: key
        ? "Upload in progress or key already used. Retry the same file shortly."
        : "Check for overlapping dates or an existing decision.",
      413: "Choose a file up to 5 MiB.",
      503: "Storage is unavailable. Please retry.",
    };
    throw Error(
      errors[response.status] ||
        "Could not complete the request. Please try again.",
    );
  }
  return response.status === 204 ? (undefined as T) : response.json();
}
export function useList<T>(path: string) {
  const [tick, reload] = useState(0);
  const [state, set] = useState<{ path: string; items?: T[]; error?: string }>({
    path,
  });
  useEffect(() => {
    let live = true;
    set({ path });
    api<T[]>(path)
      .then((items) => live && set({ path, items }))
      .catch((e) => live && set({ path, error: e.message }));
    return () => {
      live = false;
    };
  }, [path, tick]);
  return {
    ...(state.path === path ? state : { path }),
    refresh: () => reload((n) => n + 1),
  };
}
export function date(value: string) {
  return new Date(
    value.length === 10 ? value + "T12:00:00" : value,
  ).toLocaleDateString("en-GB", {
    day: "numeric",
    month: "short",
    year: "numeric",
  });
}
