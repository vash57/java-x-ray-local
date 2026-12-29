import React, { useLayoutEffect, useMemo, useRef, useState } from 'react';

const SIMPLE = ['string', 'boxed'];
const same = (a, b) => a && b && a.text === b.text && a.ref === b.ref;

/** Stack frames on the left, heap objects on the right, and an arrow for every reference. */
export default function Memory({ step, previous, inline }) {
  const box = useRef(null);
  const [arrows, setArrows] = useState([]);
  const [size, setSize] = useState({ w: 0, h: 0 });
  const [hover, setHover] = useState(null);

  const kinds = useMemo(() => new Map(step.heap.map((o) => [o.id, o.kind])), [step]);
  const oldHeap = useMemo(() => new Map((previous?.heap || []).map((o) => [o.id, o])), [previous]);
  const hidden = (kind) => inline && SIMPLE.includes(kind);
  const heap = step.heap.filter((o) => !hidden(o.kind));
  const frames = [...step.frames].reverse(); // newest on top, like a stack of plates

  useLayoutEffect(() => {
    const draw = () => {
      const root = box.current;
      if (!root) return;
      const origin = root.getBoundingClientRect();
      const x = (px) => px - origin.left + root.scrollLeft;
      const y = (px) => px - origin.top + root.scrollTop;
      const found = [];
      root.querySelectorAll('[data-from]').forEach((dot, n) => {
        const target = root.querySelector(`[data-heap="${dot.dataset.from}"]`);
        if (!target) return;
        const a = dot.getBoundingClientRect();
        const b = target.getBoundingClientRect();
        const sx = x(a.right) + 2;
        const sy = y(a.top + a.height / 2);
        const fromHeap = dot.closest('[data-heap]');
        let d;
        if (fromHeap) {
          // object to object: leave on the right and come back in at the right edge of the target
          const ex = x(b.right) + 2;
          const ey = y(b.top) + 14;
          const bulge = Math.max(sx, ex) + 46;
          d = `M${sx},${sy} C${bulge},${sy} ${bulge},${ey} ${ex},${ey}`;
        } else {
          const ex = x(b.left) - 3;
          const ey = y(b.top) + Math.min(16, b.height / 2);
          const bend = Math.max(30, (ex - sx) / 2);
          d = `M${sx},${sy} C${sx + bend},${sy} ${ex - bend},${ey} ${ex},${ey}`;
        }
        found.push({ key: n, d, id: Number(dot.dataset.from) });
      });
      setArrows(found);
      setSize({ w: root.scrollWidth, h: root.scrollHeight });
    };
    draw();
    window.addEventListener('resize', draw);
    return () => window.removeEventListener('resize', draw);
  }, [step, inline]);

  const Value = ({ value, changed }) => {
    const cls = changed ? 'value changed' : 'value';
    if (value.ref == null) {
      return <span className={cls + (value.text === 'null' ? ' null' : '')}>{value.text}</span>;
    }
    if (hidden(kinds.get(value.ref))) {
      return <span className={cls}>{value.text}</span>;
    }
    return (
      <span className={cls + ' reference'} onMouseEnter={() => setHover(value.ref)} onMouseLeave={() => setHover(null)}>
        #{value.ref}
        <span className="dot" data-from={value.ref} />
      </span>
    );
  };

  const fieldChanged = (object, field) => {
    const before = oldHeap.get(object.id);
    if (!before || !previous) return false;
    const old = before.fields.find((f) => f.name === field.name);
    return !old || !same(old.value, field.value);
  };

  const varChanged = (frameIndex, v) => {
    // frameIndex counts from main; only compare when the same method was in that place one step ago
    const before = previous?.frames[frameIndex];
    const now = step.frames[frameIndex];
    if (!before || before.method !== now.method || step.type === 'CALL') return false;
    const old = before.vars.find((o) => o.name === v.name);
    return !old || !same(old.value, v.value);
  };

  const renderObject = (o) => {
    const cells = o.kind === 'array' || o.kind === 'list' || o.kind === 'set';
    return (
      <div key={o.id} data-heap={o.id} className={`object ${o.kind}` + (hover === o.id ? ' hot' : '') + (previous && !oldHeap.has(o.id) ? ' fresh' : '')}>
        <div className="object-head">
          <b>{o.type}</b> <span className="id">#{o.id}</span>
          {o.text && !SIMPLE.includes(o.kind) && o.kind !== 'other' && <span className="note">{o.text}</span>}
        </div>
        {(SIMPLE.includes(o.kind) || o.kind === 'other') && o.text && <div className="plain">{o.text}</div>}
        {o.kind === 'other' && !o.text && <div className="plain muted">library object</div>}
        {cells && (
          <div className="cells">
            {o.fields.length === 0 && <span className="muted">empty</span>}
            {o.fields.map((f, i) => (
              <div className="cell" key={i}>
                {o.kind !== 'set' && <span className="index">{f.name}</span>}
                <Value value={f.value} changed={o.kind !== 'set' && fieldChanged(o, f)} />
              </div>
            ))}
          </div>
        )}
        {(o.kind === 'object' || o.kind === 'map') && (
          <table>
            <tbody>
              {o.fields.length === 0 && (
                <tr>
                  <td className="muted">{o.kind === 'map' ? 'empty' : 'no fields'}</td>
                </tr>
              )}
              {o.fields.map((f) => (
                <tr key={f.name}>
                  <td className="name">{f.name}</td>
                  {o.kind === 'object' && <td className="type">{f.type}</td>}
                  <td>
                    <Value value={f.value} changed={fieldChanged(o, f)} />
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    );
  };

  return (
    <div className="memory" ref={box}>
      <svg className="arrows" width={size.w} height={size.h} aria-hidden="true">
        <defs>
          <marker id="tip" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto">
            <path d="M0,0 L10,5 L0,10 z" />
          </marker>
          <marker id="tip-hot" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto">
            <path d="M0,0 L10,5 L0,10 z" />
          </marker>
        </defs>
        {arrows.map((a) => (
          <path key={a.key} d={a.d} className={hover === a.id ? 'hot' : ''} markerEnd={hover === a.id ? 'url(#tip-hot)' : 'url(#tip)'} />
        ))}
      </svg>

      <section className="stack">
        <h3>
          Stack <small>one frame per method call</small>
        </h3>
        {frames.length === 0 && <p className="muted">The stack is empty.</p>}
        {frames.map((f, i) => {
          const fromMain = step.frames.length - 1 - i;
          return (
            <div key={fromMain} className={'frame' + (i === 0 ? ' active' : '')}>
              <div className="frame-head">
                <b>{f.method}</b>
                {f.line > 0 && <span className="note">{i === 0 ? 'running' : 'waiting'} at line {f.line}</span>}
              </div>
              {f.vars.length > 0 ? (
                <table>
                  <tbody>
                    {f.vars.map((v) => (
                      <tr key={v.name}>
                        <td className="name">{v.name}</td>
                        <td className="type">{v.type}</td>
                        <td>
                          <Value value={v.value} changed={varChanged(fromMain, v)} />
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              ) : (
                f.line > 0 && <div className="muted small">no local variables yet</div>
              )}
            </div>
          );
        })}
      </section>

      <section className="heap">
        <h3>
          Heap <small>objects and arrays made with new</small>
        </h3>
        {step.statics.length > 0 && (
          <div className="object statics">
            <div className="object-head">
              <b>Static fields</b> <span className="note">stored once per class</span>
            </div>
            <table>
              <tbody>
                {step.statics.map((v) => {
                  const old = previous?.statics.find((o) => o.name === v.name);
                  return (
                    <tr key={v.name}>
                      <td className="name">{v.name}</td>
                      <td className="type">{v.type}</td>
                      <td>
                        <Value value={v.value} changed={!!old && !same(old.value, v.value)} />
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
        {heap.length === 0 && <p className="muted">No objects on the heap{inline && step.heap.length > 0 ? ' (strings are shown inside the variables)' : ''}.</p>}
        <div className="objects">{heap.map(renderObject)}</div>
      </section>
    </div>
  );
}
