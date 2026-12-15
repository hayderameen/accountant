import { useState } from "react";
import { api, formatMoney, type EntityActivityItem } from "../api/client";
import { EditEntrySheet } from "./EditEntrySheet";

async function saveActivityMemo(item: EntityActivityItem, memo: string) {
  if (!item.sourceId) throw new Error("This entry cannot be edited");
  if (item.source === "obligation") {
    await api.updateObligation(item.sourceId, { memo });
  } else if (item.source === "loan") {
    await api.updateLoanTransaction(item.sourceId, { memo });
  } else if (item.source === "transaction") {
    await api.updateTransaction(item.sourceId, { memo });
  } else {
    throw new Error("This entry cannot be edited");
  }
}

export function LoanActivityItem({
  item,
  onUpdated,
}: {
  item: EntityActivityItem;
  /** When provided, tapping the row opens a memo editor */
  onUpdated?: (memo: string) => void;
}) {
  const [editing, setEditing] = useState(false);
  const editable = Boolean(onUpdated && item.source && item.sourceId);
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
    <div
      className="list-row items-center"
      style={editable ? { cursor: "pointer" } : undefined}
      role={editable ? "button" : undefined}
      tabIndex={editable ? 0 : undefined}
      aria-label={editable ? `Edit ${item.label}` : undefined}
      onClick={editable ? () => setEditing(true) : undefined}
      onKeyDown={
        editable
          ? (e) => {
              if (e.target !== e.currentTarget) return;
              if (e.key === "Enter" || e.key === " ") {
                e.preventDefault();
                setEditing(true);
              }
            }
          : undefined
      }
    >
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
      {editing && onUpdated && (
        <div onClick={(e) => e.stopPropagation()} onKeyDown={(e) => e.stopPropagation()}>
          <EditEntrySheet
            title={`Edit ${item.label.toLowerCase()}`}
            subtitle={`${sign}${formatMoney(item.amount, item.currency)} · ${new Date(item.date).toLocaleDateString()}`}
            memo={item.memo ?? ""}
            lockedNote="Only the memo can be edited on loan entries."
            onClose={() => setEditing(false)}
            onSave={async ({ memo }) => {
              await saveActivityMemo(item, memo);
              onUpdated(memo.trim());
            }}
          />
        </div>
      )}
    </div>
  );
}
