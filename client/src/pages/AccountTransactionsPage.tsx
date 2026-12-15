import { useParams } from "react-router-dom";
import { api, formatMoney } from "../api/client";
import { FilteredLedgerView } from "../components/FilteredLedgerView";

export function AccountTransactionsPage() {
  const { accountId } = useParams<{ accountId: string }>();

  return (
    <FilteredLedgerView
      cacheKey={accountId ? `account:${accountId}` : null}
      backTo="/accounts"
      backLabel="Back to accounts"
      emptyText="No transactions in this account for this period."
      load={async (from, to) => {
        const [accounts, transactions] = await Promise.all([
          api.getAccounts(),
          api.getTransactions({ accountId: accountId!, from, to }),
        ]);
        const account = accounts.find((a) => a._id === accountId);
        return {
          title: account?.name ?? "Account",
          eyebrow: account
            ? `Balance ${formatMoney(account.balance, account.currency)}`
            : undefined,
          transactions,
        };
      }}
    />
  );
}
