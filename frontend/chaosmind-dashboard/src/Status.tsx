export const short = (id: string) => id.slice(0, 8);
export function Status({ value }: { value: string }) {
  const tone = ["Healthy", "Resolved", "Accepted"].includes(value)
    ? "good"
    : ["Unavailable", "Open", "Unsupported", "Degraded"].includes(value)
      ? "bad"
      : "muted";
  return (
    <span className={"status " + tone}>
      <i />
      {value}
    </span>
  );
}
