/** Rows of the same height as the real ones, so that nothing below moves when the data arrives. */
export function SkeletonRows({ rows, what }: { rows: number; what: string }) {
  return (
    <div role="status" className="skeleton-rows">
      <span className="visually-hidden">Loading {what}</span>
      {Array.from({ length: rows }, (_, index) => (
        <div key={index} className="skeleton-line">
          <span className="skeleton skeleton-row" />
          <span className="skeleton skeleton-row" />
        </div>
      ))}
    </div>
  );
}
