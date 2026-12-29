import React, { useMemo, useRef, useState } from 'react';

// The standard complexity classes, slowest-growing first.
const STANDARD = [
  { label: 'O(1)', name: 'Constant', nPow: 0, logPow: 0, exp: 0 },
  { label: 'O(log n)', name: 'Logarithmic', nPow: 0, logPow: 1, exp: 0 },
  { label: 'O(n)', name: 'Linear', nPow: 1, logPow: 0, exp: 0 },
  { label: 'O(n log n)', name: 'Linearithmic', nPow: 1, logPow: 1, exp: 0 },
  { label: 'O(n²)', name: 'Quadratic', nPow: 2, logPow: 0, exp: 0 },
  { label: 'O(n³)', name: 'Cubic', nPow: 3, logPow: 0, exp: 0 },
  { label: 'O(2ⁿ)', name: 'Exponential', nPow: 0, logPow: 0, exp: 2 },
  { label: 'O(n!)', name: 'Factorial', nPow: 0, logPow: 0, exp: -1 },
];
const same = (a, b) => Math.abs(a.nPow - b.nPow) < 1e-9 && a.logPow === b.logPow && a.exp === b.exp;

/** Estimated number of basic steps for an input of size n. Big-O hides constant factors, so they are taken as 1. */
export function steps(order, n) {
  let value = Math.pow(n, order.nPow) * Math.pow(Math.max(Math.log2(n), order.logPow ? 1 : 0), order.logPow);
  if (order.exp === -1) for (let k = 2; k <= n; k++) value *= k;
  else if (order.exp >= 2) value *= Math.pow(order.exp, n);
  return value;
}

const SUPER = { '-': '⁻', 0: '⁰', 1: '¹', 2: '²', 3: '³', 4: '⁴', 5: '⁵', 6: '⁶', 7: '⁷', 8: '⁸', 9: '⁹' };
export function count(value) {
  if (!Number.isFinite(value)) return 'more than 10³⁰⁰';
  if (value < 1e6) return Math.round(value).toLocaleString('en-GB');
  const e = Math.floor(Math.log10(value));
  const mantissa = (value / Math.pow(10, e)).toFixed(1);
  return mantissa + ' × 10' + String(e).split('').map((d) => SUPER[d]).join('');
}

const W = 720, H = 360, LEFT = 58, RIGHT = 96, TOP = 66, BOTTOM = 38;

export default function GrowthChart({ time, space }) {
  const [maxN, setMaxN] = useState(20);
  const [scale, setScale] = useState('linear');
  const [which, setWhich] = useState('time');
  const [hover, setHover] = useState(null);
  const svg = useRef(null);
  const analysed = which === 'time' ? time : space;

  const series = useMemo(() => {
    const list = STANDARD.map((s) => ({ ...s, mine: !!analysed && same(s, analysed) }));
    if (analysed && !list.some((s) => s.mine)) list.push({ ...analysed, mine: true });
    return list;
  }, [analysed]);

  const plotW = W - LEFT - RIGHT, plotH = H - TOP - BOTTOM;
  const log = scale === 'log';
  // linear: the n² curve fills the plot, so faster curves visibly leave through the top
  const yMax = log ? 1e12 : Math.max(steps(STANDARD[4], maxN), analysed && analysed.exp === 0 ? Math.min(steps(analysed, maxN), steps(STANDARD[5], maxN)) : 0);
  const x = (n) => LEFT + ((n - 1) / (maxN - 1)) * plotW;
  const y = (v) => {
    const t = log ? Math.log10(Math.max(v, 1)) / Math.log10(yMax) : v / yMax;
    return TOP + plotH - Math.min(t, 1.2) * plotH;
  };

  const drawn = series.map((s) => {
    const points = [];
    let exit = null;
    for (let n = 1; n <= maxN; n += maxN > 60 ? 0.5 : 0.25) {
      const v = steps(s, n);
      if (v > yMax) {
        // stop where the curve crosses the top edge
        const prev = points[points.length - 1];
        if (prev) {
          const pv = steps(s, n - (maxN > 60 ? 0.5 : 0.25));
          const f = (log ? (Math.log10(yMax) - Math.log10(Math.max(pv, 1))) / (Math.log10(v) - Math.log10(Math.max(pv, 1))) : (yMax - pv) / (v - pv));
          exit = prev[0] + f * (x(n) - prev[0]);
          points.push([exit, TOP]);
        } else {
          exit = x(n);
        }
        break;
      }
      points.push([x(n), y(v)]);
    }
    return { ...s, points, exit, end: points[points.length - 1] };
  });

  // labels: at the right end of a curve, or above the plot where it leaves through the top
  const rightLabels = drawn.filter((s) => s.exit === null && s.end).sort((a, b) => a.end[1] - b.end[1]);
  let lastY = -Infinity;
  rightLabels.forEach((s) => { s.labelY = Math.max(s.end[1], lastY + 15); lastY = s.labelY; });
  const overflow = lastY - (TOP + plotH + 4);
  if (overflow > 0) rightLabels.forEach((s) => { s.labelY -= overflow; });
  const topLabels = drawn.filter((s) => s.exit !== null).sort((a, b) => a.exit - b.exit);
  const rows = [-Infinity, -Infinity, -Infinity, -Infinity];
  topLabels.forEach((s) => {
    const width = s.label.length * 8 + 12;
    let row = rows.findIndex((edge) => s.exit - width / 2 > edge);
    if (row < 0) row = rows.indexOf(Math.min(...rows));
    rows[row] = s.exit + width / 2;
    s.labelRow = row;
  });

  const ticksX = [1, ...[0.25, 0.5, 0.75, 1].map((f) => Math.round(1 + f * (maxN - 1)))].filter((v, i, a) => a.indexOf(v) === i);
  const ticksY = log ? [1, 1e3, 1e6, 1e9, 1e12] : [0, 0.25, 0.5, 0.75, 1].map((f) => f * yMax);

  const at = hover ?? maxN;
  const move = (e) => {
    const box = svg.current.getBoundingClientRect();
    const px = ((e.clientX - box.left) / box.width) * W;
    const n = Math.round(1 + ((px - LEFT) / plotW) * (maxN - 1));
    setHover(n >= 1 && n <= maxN ? n : null);
  };
  const table = [...series].sort((a, b) => steps(a, at) - steps(b, at));
  const mine = series.find((s) => s.mine);

  return (
    <div className="chart-card">
      <div className="chart-controls">
        <label>
          Input size up to n = <b>{maxN}</b>
          <input type="range" min={5} max={100} value={maxN} onChange={(e) => { setMaxN(Number(e.target.value)); setHover(null); }} aria-label="Largest input size shown" />
        </label>
        <div className="segmented small" role="group" aria-label="Vertical scale">
          <button className={!log ? 'on' : ''} onClick={() => setScale('linear')} title="Equal distances mean equal numbers of steps">Linear scale</button>
          <button className={log ? 'on' : ''} onClick={() => setScale('log')} title="Each grid line is 1000 times the one below">Log scale</button>
        </div>
        {time && space && (
          <div className="segmented small" role="group" aria-label="Which result to highlight">
            <button className={which === 'time' ? 'on' : ''} onClick={() => setWhich('time')}>Time</button>
            <button className={which === 'space' ? 'on' : ''} onClick={() => setWhich('space')}>Auxiliary space</button>
          </div>
        )}
      </div>

      <svg ref={svg} viewBox={`0 0 ${W} ${H}`} className="chart" role="img" onMouseMove={move} onMouseLeave={() => setHover(null)}
        aria-label={'Growth of the standard complexity classes for n from 1 to ' + maxN + (mine ? '. This code is ' + mine.label + '.' : '.')}>
        <defs>
          <clipPath id="plot-clip"><rect x={LEFT} y={TOP - 1} width={plotW + 2} height={plotH + 2} /></clipPath>
        </defs>
        {ticksY.map((v) => (
          <g key={v}>
            <line className="grid" x1={LEFT} x2={LEFT + plotW} y1={y(v)} y2={y(v)} />
            <text className="tick" x={LEFT - 8} y={y(v) + 4} textAnchor="end">{count(v)}</text>
          </g>
        ))}
        {ticksX.map((n) => (
          <text key={n} className="tick" x={x(n)} y={TOP + plotH + 18} textAnchor="middle">{n}</text>
        ))}
        <line className="axis" x1={LEFT} x2={LEFT + plotW} y1={TOP + plotH} y2={TOP + plotH} />
        <text className="axis-title" x={LEFT + plotW / 2} y={H - 4} textAnchor="middle">input size n</text>
        <text className="axis-title" x={LEFT - 8} y={TOP - 14} textAnchor="end">steps</text>

        <g clipPath="url(#plot-clip)">
          {drawn.filter((s) => !s.mine).map((s) => (
            <polyline key={s.label} className="curve" points={s.points.map((p) => p.join(',')).join(' ')} />
          ))}
          {drawn.filter((s) => s.mine).map((s) => (
            <polyline key={s.label} className="curve mine" points={s.points.map((p) => p.join(',')).join(' ')} />
          ))}
        </g>
        {rightLabels.map((s) => (
          <g key={s.label}>
            {Math.abs(s.labelY - s.end[1]) > 3 && <line className="leader" x1={s.end[0] + 2} y1={s.end[1]} x2={s.end[0] + 9} y2={s.labelY} />}
            <text className={'curve-label' + (s.mine ? ' mine' : '')} x={s.end[0] + 12} y={s.labelY + 4}>{s.label}</text>
          </g>
        ))}
        {topLabels.map((s) => (
          <g key={s.label}>
            <line className="leader" x1={s.exit} y1={TOP - 2} x2={s.exit} y2={TOP - 8 - s.labelRow * 15 + 3} />
            <text className={'curve-label' + (s.mine ? ' mine' : '')} x={s.exit} y={TOP - 8 - s.labelRow * 15} textAnchor="middle">{s.label}</text>
          </g>
        ))}
        {hover !== null && (
          <g>
            <line className="crosshair" x1={x(hover)} x2={x(hover)} y1={TOP} y2={TOP + plotH} />
            {drawn.map((s) => {
              const v = steps(s, hover);
              return v <= yMax ? <circle key={s.label} className={'dot' + (s.mine ? ' mine' : '')} cx={x(hover)} cy={y(v)} r={s.mine ? 5 : 3.5} /> : null;
            })}
          </g>
        )}
      </svg>

      <div className="chart-table">
        <div className="chart-table-head">
          <b>Estimated steps when n = {at}</b>
          <span className="muted small">{hover === null ? 'Move the pointer over the chart to read other sizes.' : 'Reading from the chart.'}</span>
        </div>
        <table>
          <tbody>
            {table.map((s) => (
              <tr key={s.label} className={s.mine ? 'mine' : ''}>
                <td className="mono">{s.label}</td>
                <td>{s.name}</td>
                <td className="num">{count(steps(s, at))}</td>
                <td>{s.mine && <span className="tag accent">this code{time && space && which === 'space' ? ' (space)' : ''}</span>}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <p className="disclaimer">
        These curves are theory, not measurements. They show how the <b>number of basic steps</b> grows with n when every constant factor is taken as 1.
        Real running time also depends on the computer, the JVM and those hidden constants, so read the shapes and how they compare, not the exact numbers.
      </p>
    </div>
  );
}
