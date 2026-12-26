import { Icon } from './Icon';

/** The result of the last operation. The line exists before there is a result, so nothing moves when it arrives. */
export function Note({ text }: { text: string | null }) {
  return (
    <p className="note" role="status">
      {text !== null && (
        <span>
          <Icon name="check" />
          {text}
        </span>
      )}
    </p>
  );
}
