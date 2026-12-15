import { useParams } from "react-router-dom";
import { api } from "../api/client";
import { FilteredLedgerView } from "../components/FilteredLedgerView";

export function CategoryTransactionsPage() {
  const { categoryId } = useParams<{ categoryId: string }>();

  return (
    <FilteredLedgerView
      cacheKey={categoryId ? `category:${categoryId}` : null}
      backTo="/categories"
      backLabel="Back to categories"
      emptyText="No transactions in this category for this period."
      load={async (from, to) => {
        const [categories, transactions] = await Promise.all([
          api.getCategories(),
          api.getTransactions({ categoryId: categoryId!, from, to }),
        ]);
        const category = categories.find((c) => c._id === categoryId);
        return {
          title: category?.name ?? "Category",
          eyebrow: category ? `${category.type} category` : undefined,
          transactions,
        };
      }}
    />
  );
}
