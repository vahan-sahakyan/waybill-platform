import { scaleLinear } from 'd3-scale';
import { line } from 'd3-shape';
import { api, type Point, usePolled, words } from './api';
import { Failure } from './parts';

const KM_PER_DEGREE = 111.32;
const PX = 420; // per degree, near the equator the same both ways
const x = scaleLinear([-0.15, 1.95], [0, 2.1 * PX]);
const y = scaleLinear([1.65, -0.35], [0, 2 * PX]);
const draw = line<Point>(p => x(p.longitude), p => y(p.latitude));

export function TruckMap() {
  const { data, error } = usePolled(api.map, 2000, []);
  const trucks = data?.trucks.filter(t => t.latitude != null) ?? [];
  const troubled = data?.trucks.filter(t => t.alerts.length) ?? [];
  return (
    <>
      <h1>Trucks on the way</h1>
      <p className="quiet">
        The band is how far a truck may stray from its route. {data && `${data.trucks.length} on a trip.`}
      </p>
      <Failure>{error}</Failure>
      {data?.trucks.length === 0 && import.meta.env.DEV && (
        <p>No trips at the moment. <code>make trucks</code> sends a dozen for two minutes.</p>
      )}
      {troubled.map(t => (
        <p key={t.id} className="failure">{t.truckId}: {t.alerts.map(words).join(', ')}</p>
      ))}
      <section>
        <svg className="map" viewBox={`0 0 ${2.1 * PX} ${2 * PX}`} role="img" aria-label="Map of routes and trucks">
          {data?.routes.map(route => (
            <g key={route.id}>
              <path d={draw(route.points)!} className="band" strokeWidth={(2 * route.widthKm * PX) / KM_PER_DEGREE} />
              <path d={draw(route.points)!} className="road" />
              <text x={x(route.points.at(-1)!.longitude)} y={y(route.points.at(-1)!.latitude) - 30} className="name done">
                {route.id}
              </text>
            </g>
          ))}
          {trucks.map(t => (
            <g
              key={t.id}
              className={t.alerts.length ? 'truck lost' : 'truck'}
              style={{ transform: `translate(${x(t.longitude!)}px,${y(t.latitude!)}px)` }}
            >
              <title>{t.truckId}</title>
              <circle r={t.alerts.length ? 11 : 7} />
              {t.alerts.length > 0 && <text x={18} y={5}>{t.truckId}</text>}
            </g>
          ))}
        </svg>
      </section>
    </>
  );
}
