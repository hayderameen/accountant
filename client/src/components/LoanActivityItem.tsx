import { formatMoney, type EntityActivityItem } from "../api/client";

export function LoanActivityItem({ item }: { item: EntityActivityItem }) {
  const sign = item.type === "add" ? "+" : "−";
  // Red only when you take on more debt; loan given / repayments stay green
  const isDebtIncrease = item.side === "i_owe" && item.type === "add";
  const color = isDebtIncrease ? "var(--color-red)" : "var(--color-green)";
  const title = item.memo?.trim() || item.label;
  const sideLabel =
    item.side === "i_owe"
      ? "You owe"
      : item.side === "they_owe_me"
        ? "They owe"
        : undefined;

  return (
    <div className="list-row items-center">
      <div className="min-w-0 flex-1">
        <div className="flex min-w-0 items-center gap-1.5">
          <p
            style={{ fontWeight: 500, color: "var(--color-paper)" }}
            className="truncate"
          >
            {title}
          </p>
          {sideLabel && (
            <span
              style={{
                flexShrink: 0,
                fontSize: "0.58rem",
                fontWeight: 650,
                letterSpacing: "0.05em",
                textTransform: "uppercase",
                color:
                  item.side === "i_owe"
                    ? "var(--color-red)"
                    : "var(--color-sage-bright)",
                background:
                  item.side === "i_owe"
                    ? "rgba(248,113,113,0.1)"
                    : "rgba(100,210,255,0.12)",
                border: `1px solid ${
                  item.side === "i_owe"
                    ? "rgba(248,113,113,0.22)"
                    : "rgba(100,210,255,0.22)"
                }`,
                borderRadius: 4,
                padding: "1px 5px",
              }}
            >
              {sideLabel}
            </span>
          )}
        </div>
        {item.memo?.trim() && (
          <p
            className="mt-0.5 truncate"
            style={{ fontSize: "0.78rem", color: "var(--color-mist)" }}
          >
            {item.label}
          </p>
        )}
      </div>
      <p
        className="shrink-0 tabular-nums"
        style={{ fontSize: "0.93rem", fontWeight: 600, color }}
      >
        {sign}
        {formatMoney(item.amount, item.currency)}
      </p>
    </div>
  );
}
