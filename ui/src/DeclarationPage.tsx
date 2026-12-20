import { useState } from 'react';
import { api, type Declaration, useAction, usePolled, words } from './api';
import type { Me } from './auth';
import { DutyBars } from './DutyBars';
import { Editor } from './Editor';
import { Journey } from './Journey';
import { waitingFor } from './steps';
import { Failure, LaneTag, StatusTag } from './parts';

const FINAL = ['RELEASED', 'REJECTED', 'CANCELLED'];

export function DeclarationPage({ id, me }: { id: string; me: Me }) {
  const { data: d, error, reload } = usePolled(() => api.get(id), 1500, [id]);
  const action = useAction();
  const [editing, setEditing] = useState<Declaration>();
  const [reason, setReason] = useState('');
  const act = (what: () => Promise<unknown>) => action.run(async () => { await what(); reload(); });

  if (!d) return <Failure>{error}</Failure>;
  if (editing) {
    return <Editor old={editing} done={() => { setEditing(undefined); reload(); }} />;
  }
  const holds = me.officer && d.status === 'UNDER_REVIEW' && d.officer === me.name;
  const rejected = d.history.find(m => m.to === 'REJECTED');
  return (
    <>
      <header className="title">
        <h1>{d.clientRef}</h1>
        <StatusTag status={d.status} />
        {d.lane && <LaneTag lane={d.lane} />}
      </header>
      <p className="now-line">{waitingFor(d)}</p>
      {rejected?.reason && <p>Reason: {rejected.reason}</p>}
      {!!d.riskReasons?.length && <p className="quiet">Why this lane: {d.riskReasons.map(words).join(', ')}</p>}
      <Failure>{error || action.error}</Failure>

      <section><Journey declaration={d} /></section>

      <div className="actions">
        {!me.officer && d.status === 'DRAFT' && (
          <>
            <button className="main" disabled={action.busy} onClick={() => act(() => api.lodge(id))}>Lodge</button>
            <button onClick={() => setEditing(d)}>Edit goods</button>
            <button disabled={action.busy} onClick={() => act(() => api.cancel(id))}>Cancel declaration</button>
          </>
        )}
        {holds && (
          <>
            <button className="main" disabled={action.busy} onClick={() => act(() => api.assess(id))}>
              Assess duty
            </button>
            <input
              aria-label="Reason for rejecting"
              placeholder="Reason for rejecting"
              value={reason}
              onChange={e => setReason(e.target.value)}
            />
            <button disabled={action.busy || !reason.trim()} onClick={() => act(() => api.reject(id, reason))}>
              Reject
            </button>
          </>
        )}
        {d.status === 'RELEASED' && (
          <button className="main" disabled={action.busy} onClick={() => act(() => certificate(id))}>
            Download certificate
          </button>
        )}
        {d.status === 'ASSESSED' && import.meta.env.DEV && (
          <p className="quiet">To play the bank: <code>make pay ID={id}</code></p>
        )}
      </div>

      <section>
        <h2>Goods and duty</h2>
        <DutyBars declaration={d} />
      </section>
      <Documents id={id} open={!me.officer && !FINAL.includes(d.status)} />
    </>
  );
}

async function certificate(id: string) {
  const url = URL.createObjectURL(await api.certificate(id));
  const link = Object.assign(document.createElement('a'), { href: url, download: `certificate-${id}.pdf` });
  link.click();
  URL.revokeObjectURL(url);
}

function Documents({ id, open }: { id: string; open: boolean }) {
  const { data, error, reload } = usePolled(() => api.documents(id), 10_000, [id]);
  const action = useAction();
  return (
    <section>
      <h2>Documents</h2>
      <Failure>{error || action.error}</Failure>
      {data?.length === 0 && <p className="quiet">None attached.</p>}
      <ul className="plain">
        {data?.map(doc => (
          <li key={doc.id}>
            <button
              className="link"
              onClick={() => action.run(async () => location.assign(await api.download(id, doc.id)))}
            >
              {doc.name}
            </button>{' '}
            <small>{Math.ceil(doc.size / 1024)} KB</small>
          </li>
        ))}
      </ul>
      {open && (
        <label className="file">
          {action.busy ? 'Sending...' : 'Attach a PDF, JPEG or PNG'}
          <input
            type="file"
            accept="application/pdf,image/jpeg,image/png"
            disabled={action.busy}
            onChange={e => {
              const file = e.target.files?.[0];
              e.target.value = '';
              if (file) action.run(async () => { await api.attach(id, file); reload(); });
            }}
          />
        </label>
      )}
    </section>
  );
}
