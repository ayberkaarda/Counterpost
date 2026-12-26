import { useEffect, useId, useRef } from 'react';
import { GiveUp, Lost, NotDone, WentThrough } from './answers';
import type { Operation } from './commands';
import { Dialog } from './Dialog';
import { useOperation, useOperations } from './useOperation';

interface Props {
  operation: Operation;
  onClose: () => void;
}

/** Sends an unanswered operation again, on whatever page the person is, and says what came of it. */
export function ResumeDialog({ operation, onClose }: Props) {
  const titleId = useId();
  const first = useRef<HTMLButtonElement>(null);
  const { state, sendAgain } = useOperation(operation);
  const sending = state.status === 'lost' && state.sending;

  useEffect(() => {
    void sendAgain();
  }, [sendAgain]);
  useEffect(() => {
    first.current?.focus({ preventScroll: true });
  }, [state.status]);

  return (
    <Dialog titleId={titleId} locked={sending} onDismiss={onClose}>
      {state.status === 'done' ? (
        <WentThrough
          titleId={titleId}
          first={first}
          deed={operation.words.deed}
          repeated={state.result.repeated}
          onClose={onClose}
        />
      ) : state.status === 'refused' ? (
        <NotDone
          titleId={titleId}
          first={first}
          notDone={operation.words.notDone}
          error={state.error}
          onCorrect={null}
          onClose={onClose}
        />
      ) : (
        <Lost
          titleId={titleId}
          first={first}
          operation={operation}
          error={state.status === 'lost' ? state.error : null}
          sending={sending}
          onSend={() => void sendAgain()}
          onClose={onClose}
        />
      )}
    </Dialog>
  );
}

export function GiveUpDialog({ operation, onClose }: Props) {
  const operations = useOperations();
  const titleId = useId();
  const first = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    first.current?.focus({ preventScroll: true });
  }, []);
  return (
    <Dialog titleId={titleId} locked={false} onDismiss={onClose}>
      <GiveUp
        titleId={titleId}
        first={first}
        operation={operation}
        onForget={() => {
          operations.forget(operation);
          onClose();
        }}
        onClose={onClose}
      />
    </Dialog>
  );
}
