import type { Declaration, Move, Status } from './api';

/** Column and row of every status, the way through is the first row. */
export const places: Record<Status, [number, number]> = {
  DRAFT: [0, 0],
  LODGED: [1, 0],
  UNDER_REVIEW: [2, 0],
  ASSESSED: [3, 0],
  PAID: [4, 0],
  RELEASED: [5, 0],
  CANCELLED: [1, 1],
  REJECTED: [3, 1],
};

export const moves: [Status, Status][] = [
  ['DRAFT', 'LODGED'],
  ['DRAFT', 'CANCELLED'],
  ['LODGED', 'UNDER_REVIEW'],
  ['LODGED', 'ASSESSED'],
  ['UNDER_REVIEW', 'ASSESSED'],
  ['UNDER_REVIEW', 'REJECTED'],
  ['ASSESSED', 'PAID'],
  ['PAID', 'RELEASED'],
];

export const taken = (history: Move[]) => new Set(history.map(m => `${m.from}-${m.to}`));

export function duration(from: string, to: string) {
  const ms = Date.parse(to) - Date.parse(from);
  if (ms < 1000) return `${ms} ms`;
  if (ms < 60_000) return `${(ms / 1000).toFixed(1)} s`;
  if (ms < 3_600_000) return `${Math.round(ms / 60_000)} min`;
  if (ms < 86_400_000) return `${Math.round(ms / 3_600_000)} h`;
  return `${Math.round(ms / 86_400_000)} d`;
}

/** Who has to do something now, in one sentence. */
export function waitingFor({ status, lane, officer }: Pick<Declaration, 'status' | 'lane' | 'officer'>) {
  switch (status) {
    case 'DRAFT':
      return 'Can still be changed. Nobody else sees it until it is lodged.';
    case 'LODGED':
      if (!lane) return 'The risk service is picking a lane.';
      return lane === 'GREEN'
        ? 'Green lane, no officer needed. The tariff service works out the duty.'
        : `${lane === 'RED' ? 'Red' : 'Yellow'} lane, waiting for an officer to take it.`;
    case 'UNDER_REVIEW':
      return `${officer} is checking it, then assesses the duty or rejects it.`;
    case 'ASSESSED':
      return 'The duty is fixed. Waiting for the bank to confirm the payment.';
    case 'PAID':
      return 'Paid, the goods are being released.';
    case 'RELEASED':
      return 'The goods may leave. The certificate is ready shortly after.';
    case 'REJECTED':
      return 'Rejected by an officer, this is final.';
    case 'CANCELLED':
      return 'Cancelled before it was lodged.';
  }
}
