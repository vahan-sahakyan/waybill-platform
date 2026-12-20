import type { ReactNode } from 'react';
import { type Lane, type Status, words } from './api';

export const StatusTag = ({ status }: { status: Status }) => <span className={`tag ${status}`}>{words(status)}</span>;
export const LaneTag = ({ lane }: { lane: Lane }) => <span className={`lane ${lane}`}>{words(lane)} lane</span>;
export const Failure = ({ children }: { children?: ReactNode }) =>
  children ? <p className="failure" role="alert">{children}</p> : null;
