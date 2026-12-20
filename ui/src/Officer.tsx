import { scaleLinear } from 'd3-scale';
import { useState } from 'react';
import { api, money, useAction, usePolled, words } from './api';
import { Failure, LaneTag, StatusTag } from './parts';

const STATUSES = ['LODGED', 'UNDER_REVIEW', 'ASSESSED', 'PAID', 'RELEASED', 'REJECTED'];
const LANES = ['GREEN', 'YELLOW', 'RED'];

export function Officer() {
  const [filter, setFilter] = useState({ q: '', status: '', lane: '' });
  const { data, error } = usePolled(() => api.search(filter), 3000, [filter]);
  const take = useAction();
  const [empty, setEmpty] = useState(false);
  const pick = (part: 'status' | 'lane', value: string) =>
    setFilter({ ...filter, [part]: filter[part] === value ? '' : value });

  return (
    <>
      <header className="title">
        <h1>Declarations</h1>
        <button
          className="main"
          disabled={take.busy}
          onClick={() => take.run(async () => {
            const next = await api.next();
            setEmpty(!next);
            if (next) location.hash = `/declarations/${next.id}`;
          })}
        >
          Take the next one
        </button>
        {empty && <span className="quiet">Nobody is waiting.</span>}
      </header>
      <input
        type="search"
        className="search"
        aria-label="Search"
        placeholder="Goods, code, reference or trader"
        value={filter.q}
        onChange={e => setFilter({ ...filter, q: e.target.value })}
      />
      <Failure>{error || take.error}</Failure>
      {data && (
        <>
          <div className="charts">
            <Counts title="By lane" names={LANES} counts={data.byLane} chosen={filter.lane} pick={v => pick('lane', v)} />
            <Counts title="By status" names={STATUSES} counts={data.byStatus} chosen={filter.status} pick={v => pick('status', v)} />
          </div>
          <p className="quiet">{data.total} found{data.next && ', the first 20 are shown'}. A second or two behind.</p>
          <div className="scroll">
            <table>
              <thead>
                <tr><th>Reference</th><th>Trader</th><th>Goods</th><th>Status</th><th>Lane</th><th className="n">Value</th><th className="n">Duty</th></tr>
              </thead>
              <tbody>
                {data.declarations.map(d => (
                  <tr key={d.id}>
                    <td><a href={`#/declarations/${d.id}`}>{d.clientRef}</a></td>
                    <td>{d.traderId}</td>
                    <td>{d.goods.join(', ')}</td>
                    <td><StatusTag status={d.status} /></td>
                    <td>{d.lane && <LaneTag lane={d.lane} />}</td>
                    <td className="n">{money(d.totalValue)}</td>
                    <td className="n">{money(d.totalDuty)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </>
  );
}

type CountsProps = {
  title: string;
  names: string[];
  counts: Record<string, number>;
  chosen: string;
  pick: (name: string) => void;
};

/** Bars that are filters: a click keeps only that group. */
function Counts({ title, names, counts, chosen, pick }: CountsProps) {
  const width = scaleLinear([0, Math.max(...Object.values(counts), 1)], [0, 100]);
  return (
    <section>
      <h2>{title}</h2>
      {names.map(name => (
        <button key={name} className="count" aria-pressed={chosen === name} onClick={() => pick(name)}>
          <span>{words(name)}</span>
          <span className="bar"><span className={`fill ${name}`} style={{ width: `${width(counts[name] ?? 0)}%` }} /></span>
          <span className="n">{counts[name] ?? 0}</span>
        </button>
      ))}
    </section>
  );
}
