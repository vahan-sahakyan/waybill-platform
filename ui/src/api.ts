import { useCallback, useEffect, useState } from 'react';
import { loginAgain, token } from './auth';

export type Status =
  'DRAFT' | 'LODGED' | 'UNDER_REVIEW' | 'ASSESSED' | 'PAID' | 'RELEASED' | 'REJECTED' | 'CANCELLED';
export type Lane = 'GREEN' | 'YELLOW' | 'RED';
export type Goods = {
  goodsCode: string;
  description: string;
  origin: string;
  quantity: number;
  customsValue: number;
};
export type Line = Goods & { lineNo: number; dutyRate: number | null; dutyAmount: number | null };
export type Move = { from: Status | null; to: Status; actor: string; reason: string | null; at: string };
export type Declaration = {
  id: string;
  clientRef: string;
  status: Status;
  version: number;
  lane: Lane | null;
  riskReasons: string[] | null;
  officer: string | null;
  totalValue: number;
  totalDuty: number | null;
  tariffVersion: number | null;
  lines: Line[];
  history: Move[];
};
export type Summary = Pick<Declaration, 'id' | 'clientRef' | 'status' | 'totalValue' | 'totalDuty'> & {
  createdAt: string;
  lineCount: number;
};
export type Found = {
  total: number;
  declarations: (Pick<Declaration, 'id' | 'clientRef' | 'status' | 'totalValue' | 'totalDuty'> & {
    traderId: string;
    lane?: Lane;
    goods: string[];
  })[];
  byStatus: Partial<Record<Status, number>>;
  byLane: Partial<Record<Lane, number>>;
  next: string | null;
};
export type Doc = { id: string; name: string; type: string; size: number };
type Signed = { method: string; url: string; headers: Record<string, string> };
export type Point = { latitude: number; longitude: number };
export type TransitMap = {
  routes: { id: string; points: Point[]; widthKm: number }[];
  trucks: {
    id: string;
    truckId: string;
    route: string;
    lastAt: string | null;
    latitude: number | null;
    longitude: number | null;
    alerts: string[];
  }[];
};

async function send(method: string, path: string, body?: unknown, headers: Record<string, string> = {}) {
  const response = await fetch(path, {
    method,
    headers: {
      Authorization: `Bearer ${await token()}`,
      ...(body ? { 'Content-Type': 'application/json' } : {}),
      ...headers,
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  if (response.status === 401) {
    await loginAgain();
  }
  if (!response.ok) {
    const problem = await response.json().catch(() => null);
    throw new Error(problem?.detail || problem?.title || `The server answered ${response.status}`);
  }
  return response;
}

async function call<T>(method: string, path: string, body?: unknown, headers?: Record<string, string>) {
  const response = await send(method, path, body, headers);
  return (response.status === 204 ? null : await response.json()) as T;
}

const one = (id: string) => `/v1/declarations/${id}`;

export const api = {
  mine: (status: string, after?: string) => {
    const query = new URLSearchParams({ ...(status && { status }), ...(after && { after }) });
    return call<Summary[]>('GET', `/v1/declarations?${query}`);
  },
  get: (id: string) => call<Declaration>('GET', one(id)),
  create: (clientRef: string, lines: Goods[]) =>
    call<Declaration>('POST', '/v1/declarations', { clientRef, lines }),
  edit: (d: Declaration, lines: Goods[]) =>
    call<Declaration>('PUT', one(d.id), { lines }, { 'If-Match': String(d.version) }),
  lodge: (id: string) => call<Declaration>('POST', `${one(id)}/lodge`),
  cancel: (id: string) => call<Declaration>('POST', `${one(id)}/cancel`),
  next: () => call<Declaration | null>('POST', '/v1/reviews/next'),
  assess: (id: string) => call<Declaration>('POST', `/v1/reviews/${id}/assess`),
  reject: (id: string, reason: string) => call<Declaration>('POST', `/v1/reviews/${id}/reject`, { reason }),
  search: (filter: Record<string, string>) =>
    call<Found>('GET', `/v1/search?${new URLSearchParams(Object.entries(filter).filter(([, v]) => v))}`),
  map: () => call<TransitMap>('GET', '/v1/transit/map'),
  documents: (id: string) => call<Doc[]>('GET', `${one(id)}/documents`),
  certificate: async (id: string) => (await send('GET', `/v1/notices/${id}/certificate`)).blob(),

  /** Announces the file, sends it to the bucket, then says that it is there. */
  attach: async (id: string, file: File) => {
    const digest = new Uint8Array(await crypto.subtle.digest('SHA-256', await file.arrayBuffer()));
    const sha256 = [...digest].map(b => b.toString(16).padStart(2, '0')).join('');
    const { document, upload } = await call<{ document: Doc; upload: Signed | null }>(
      'POST',
      `${one(id)}/documents`,
      { name: file.name, type: file.type, size: file.size, sha256 },
    );
    if (!upload) return;
    const { 'content-length': _, ...headers } = upload.headers;
    const to = new URL(upload.url);
    const sent = await fetch(`/files${to.pathname}${to.search}`, { method: upload.method, headers, body: file });
    if (!sent.ok) throw new Error('The file was refused');
    await call('POST', `${one(id)}/documents/${document.id}/complete`);
  },
  download: async (id: string, document: string) =>
    (await call<{ download: Signed }>('GET', `${one(id)}/documents/${document}`)).download.url,
};

/** Loads now and then again and again, so changes made by other services show up. */
export function usePolled<T>(load: () => Promise<T>, every: number, deps: unknown[]) {
  const [data, setData] = useState<T>();
  const [error, setError] = useState('');
  const [round, setRound] = useState(0);

  useEffect(() => {
    let current = true;
    let timer: number;
    const run = async () => {
      try {
        const loaded = await load();
        if (!current) return;
        setData(loaded);
        setError('');
      } catch (e) {
        if (current) setError((e as Error).message);
      }
      if (current) timer = window.setTimeout(run, every);
    };
    run();
    return () => {
      current = false;
      clearTimeout(timer);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [every, round, ...deps]);

  return { data, error, reload: useCallback(() => setRound(r => r + 1), []) };
}

/** Runs one action at a time and keeps what went wrong. */
export function useAction() {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const run = async (action: () => Promise<unknown>) => {
    setBusy(true);
    setError('');
    try {
      await action();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  };
  return { busy, error, run };
}

const number = new Intl.NumberFormat('en', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
export const money = (value: number | null | undefined) => (value == null ? '-' : number.format(value));
export const words = (text: string) => text.charAt(0) + text.slice(1).toLowerCase().replace(/_/g, ' ');
