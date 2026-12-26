interface Props {
  query: { hasNextPage: boolean; isFetchingNextPage: boolean; fetchNextPage: () => unknown };
  children: string;
}

/** Fetches the next page of a list, as long as the service says that there is one. */
export function LoadMore({ query, children }: Props) {
  if (!query.hasNextPage) return null;
  return (
    <button
      type="button"
      className="button full-on-phone more"
      aria-busy={query.isFetchingNextPage}
      onClick={() => void query.fetchNextPage()}
    >
      {children}
    </button>
  );
}
