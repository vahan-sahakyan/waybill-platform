import { scaleLinear } from 'd3-scale';
import { type Declaration, money } from './api';

/** The goods as a table, with the value and the duty on one scale. */
export function DutyBars({ declaration: d }: { declaration: Declaration }) {
  const most = Math.max(...d.lines.map(l => l.customsValue + (l.dutyAmount ?? 0)), 1);
  const width = scaleLinear([0, most], [0, 100]);
  const assessed = d.totalDuty != null;
  return (
    <div className="scroll">
      <table>
        <thead>
          <tr>
            <th>Goods</th>
            <th>Origin</th>
            <th className="n">Quantity</th>
            <th className="n">Value</th>
            <th className="n">Rate</th>
            <th className="n">Duty</th>
            <th className="wide">
              <i className="key value" /> value {assessed && <><i className="key duty" /> duty on top</>}
            </th>
          </tr>
        </thead>
        <tbody>
          {d.lines.map(l => (
            <tr key={l.lineNo}>
              <td>{l.description} <small>{l.goodsCode}</small></td>
              <td>{l.origin}</td>
              <td className="n">{l.quantity}</td>
              <td className="n">{money(l.customsValue)}</td>
              <td className="n">{l.dutyRate == null ? '-' : `${l.dutyRate}%`}</td>
              <td className="n">{money(l.dutyAmount)}</td>
              <td>
                <div className="bar">
                  <span className="value" style={{ width: `${width(l.customsValue)}%` }} />
                  <span className="duty" style={{ width: `${width(l.dutyAmount ?? 0)}%` }} />
                </div>
              </td>
            </tr>
          ))}
        </tbody>
        <tfoot>
          <tr>
            <td colSpan={3}>Total {d.tariffVersion && <small>tariff version {d.tariffVersion}</small>}</td>
            <td className="n">{money(d.totalValue)}</td>
            <td />
            <td className="n">{money(d.totalDuty)}</td>
            <td />
          </tr>
        </tfoot>
      </table>
    </div>
  );
}
