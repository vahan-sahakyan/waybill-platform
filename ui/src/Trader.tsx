import { useState } from 'react';
import { api, money, type Status, type Summary, usePolled, words } from './api';
import { places } from './steps';
import { Failure, StatusTag } from './parts';

export function Trader() {
  const [status, setStatus] = useState('');
  const [older, setOlder] = useState<Summary[]>([]);
  const [end, setEnd] = useState(false);
  const { data, error } = usePolled(() => api.mine(status), 3000, [status]);
  // a newer one may have pushed the last of the first page into the second
  const rows = data && [...data, ...older.filter(o => !data.some(d => d.id === o.id))];
  const more = async () => {
    const page = await api.mine(status, rows!.at(-1)!.id);
    setOlder([...older, ...page]);
    setEnd(page.length < 50);
  };
  return (
    <>
      <header className="title">
        <h1>My declarations</h1>
        <a className="button main" href="#/new">New declaration</a>
      </header>
      <label>
        Status{' '}
        <select value={status} onChange={e => { setStatus(e.target.value); setOlder([]); setEnd(false); }}>
          <option value="">All</option>
          {(Object.keys(places) as Status[]).map(s => <option key={s} value={s}>{words(s)}</option>)}
        </select>
      </label>
      <Failure>{error}</Failure>
      {rows?.length === 0 && <p className="quiet">Nothing here yet.</p>}
      {!!rows?.length && (
        <div className="scroll">
          <table>
            <thead>
              <tr><th>Reference</th><th>Status</th><th className="n">Lines</th><th className="n">Value</th><th className="n">Duty</th><th>Created</th></tr>
            </thead>
            <tbody>
              {rows.map(d => (
                <tr key={d.id}>
                  <td><a href={`#/declarations/${d.id}`}>{d.clientRef}</a></td>
                  <td><StatusTag status={d.status} /></td>
                  <td className="n">{d.lineCount}</td>
                  <td className="n">{money(d.totalValue)}</td>
                  <td className="n">{money(d.totalDuty)}</td>
                  <td>{new Date(d.createdAt).toLocaleString()}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {data && data.length === 50 && !end && <button onClick={more}>Older</button>}
    </>
  );
}
