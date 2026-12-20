import { useState } from 'react';
import { api, type Declaration, type Goods, useAction } from './api';
import { Failure } from './parts';

// what the invented tariff knows
const KNOWN: [string, string][] = [
  ['0901.21', 'Roasted coffee'],
  ['6403.59', 'Leather shoes'],
  ['8471.30', 'Laptops'],
  ['8703.23', 'Cars'],
];
const EMPTY: Goods = { goodsCode: '0901.21', description: 'Roasted coffee', origin: 'BR', quantity: 10, customsValue: 1000 };

export function Editor({ old, done }: { old?: Declaration; done?: () => void }) {
  const [ref, setRef] = useState(old?.clientRef ?? `order-${Date.now().toString(36)}`);
  const [lines, setLines] = useState<Goods[]>(
    old?.lines.map(({ goodsCode, description, origin, quantity, customsValue }) =>
      ({ goodsCode, description, origin, quantity, customsValue })) ?? [EMPTY],
  );
  const { busy, error, run } = useAction();
  const change = (i: number, part: Partial<Goods>) =>
    setLines(all => all.map((l, n) => (n === i ? { ...l, ...part } : l)));

  const save = () =>
    run(async () => {
      if (old) {
        await api.edit(old, lines);
        done?.();
      } else {
        // the same reference twice opens the first one, so a second click is harmless
        location.hash = `/declarations/${(await api.create(ref, lines)).id}`;
      }
    });

  return (
    <form onSubmit={e => { e.preventDefault(); save(); }}>
      <h1>{old ? `Edit ${old.clientRef}` : 'New declaration'}</h1>
      <Failure>{error}</Failure>
      {!old && <label>Your reference <input required value={ref} onChange={e => setRef(e.target.value)} /></label>}
      {lines.map((l, i) => (
        <fieldset key={i}>
          <label>
            Goods
            <select
              value={l.goodsCode}
              onChange={e =>
                change(i, { goodsCode: e.target.value, description: KNOWN.find(([c]) => c === e.target.value)?.[1] })}
            >
              {KNOWN.some(([c]) => c === l.goodsCode) || <option>{l.goodsCode}</option>}
              {KNOWN.map(([code, name]) => <option key={code} value={code}>{code} {name}</option>)}
            </select>
          </label>
          <label>Description <input required value={l.description} onChange={e => change(i, { description: e.target.value })} /></label>
          <label>
            Origin
            <input
              required
              size={3}
              maxLength={2}
              pattern="[A-Z]{2}"
              title="Two letters, like BR"
              value={l.origin}
              onChange={e => change(i, { origin: e.target.value.toUpperCase() })}
            />
          </label>
          <label>Quantity <input required type="number" min="0.0001" step="any" value={l.quantity} onChange={e => change(i, { quantity: e.target.valueAsNumber })} /></label>
          <label>Value <input required type="number" min="0" step="any" value={l.customsValue} onChange={e => change(i, { customsValue: e.target.valueAsNumber })} /></label>
          {lines.length > 1 && <button type="button" onClick={() => setLines(lines.filter((_, n) => n !== i))}>Remove</button>}
        </fieldset>
      ))}
      <p className="quiet">
        Cars go to the red lane. More than 10,000, or less than 1 per unit, goes to yellow. Everything else is green.
      </p>
      <div className="actions">
        <button className="main" disabled={busy}>{old ? 'Save' : 'Create draft'}</button>
        <button type="button" onClick={() => setLines([...lines, EMPTY])}>Add goods</button>
        {old && <button type="button" onClick={done}>Back</button>}
      </div>
    </form>
  );
}
