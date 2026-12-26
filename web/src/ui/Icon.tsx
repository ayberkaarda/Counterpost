const PATHS = {
  check: 'M4 10.5l4 4 8-9',
  cross: 'M5.5 5.5l9 9M14.5 5.5l-9 9',
  warning: 'M10 3 2.5 16.5h15zM10 8.5v3.5M10 14.4v.1',
  refused: 'M6.5 6.5l7 7M13.5 6.5l-7 7M10 1.5a8.5 8.5 0 1 0 0 17 8.5 8.5 0 0 0 0-17z',
  error: 'M10 5v6M10 14.4v.1M10 2a8 8 0 1 0 0 16 8 8 0 0 0 0-16z',
  chevron: 'M7.5 5l5 5-5 5',
} as const;

export function Icon({ name, size = 20 }: { name: keyof typeof PATHS; size?: number }) {
  return (
    <svg
      aria-hidden="true"
      width={size}
      height={size}
      viewBox="0 0 20 20"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      <path d={PATHS[name]} />
    </svg>
  );
}
