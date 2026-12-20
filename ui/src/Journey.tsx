import { scalePoint } from 'd3-scale';
import { curveBumpX, line } from 'd3-shape';
import { type Declaration, type Status, words } from './api';
import { duration, moves, places, taken } from './steps';

const x = scalePoint<number>().domain([0, 1, 2, 3, 4, 5]).range([70, 850]);
const y = (row: number) => 80 + row * 100;
const curve = line().curve(curveBumpX);

function path(from: Status, to: Status) {
  const [a, b] = [places[from], places[to]];
  const [x1, y1, x2, y2] = [x(a[0])!, y(a[1]), x(b[0])!, y(b[1])];
  if (a[1] === b[1] && b[0] - a[0] > 1) {
    // over the officer's step
    const middle = (x1 + x2) / 2;
    return curve([[x1, y1], [middle, y1 - 62], [x2, y2]])!;
  }
  return curve([[x1, y1], [x2, y2]])!;
}

/** All ways a declaration can take, and the one it took. */
export function Journey({ declaration: d }: { declaration: Declaration }) {
  const way = taken(d.history);
  const steps = new Map(d.history.map((move, i) => [move.to, { move, before: d.history[i - 1] }]));
  const finished = ['RELEASED', 'REJECTED', 'CANCELLED'].includes(d.status);
  return (
    <div className="scroll">
      <svg className="journey" viewBox="0 0 920 232" role="img" aria-label={`Status: ${words(d.status)}`}>
        {moves.map(([from, to]) => (
          <path key={from + to} d={path(from, to)} className={way.has(`${from}-${to}`) ? 'way taken' : 'way'} />
        ))}
        <text x={(x(1)! + x(3)!) / 2} y={12} className="hint">green lane</text>
        {(Object.keys(places) as Status[]).map(status => {
          const step = steps.get(status);
          const [column, row] = places[status];
          const now = status === d.status;
          return (
            <g key={status} transform={`translate(${x(column)},${y(row)})`}>
              {now && !finished && <circle r={10} className="pulse" />}
              <circle r={10} className={`stop ${step ? 'done' : ''} ${now ? `now ${status}` : ''}`} />
              <text y={30} className={step ? 'name done' : 'name'}>{words(status)}</text>
              {step && (
                <text y={46} className="hint">
                  {step.move.actor}
                  {step.before && `, +${duration(step.before.at, step.move.at)}`}
                </text>
              )}
            </g>
          );
        })}
      </svg>
    </div>
  );
}
