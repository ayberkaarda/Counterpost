import type { ReactNode } from 'react';
import './Message.css';

interface Props {
  title: string;
  heading?: 'h1' | 'h2';
  children?: ReactNode;
}

/** Says in words why there is nothing else to see. */
export function Message({ title, heading: Heading = 'h2', children }: Props) {
  return (
    <div className="message">
      <Heading className={Heading === 'h1' ? 'page-title' : 'section-title'}>{title}</Heading>
      {children}
    </div>
  );
}
