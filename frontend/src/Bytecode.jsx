import React, { useEffect, useRef, useState } from 'react';
import { explain } from './opcodes.js';

/**
 * The javap -c listing of one method, with the instructions of the current line marked,
 * and the operand stack, which can be stepped through one instruction at a time.
 */
export default function Bytecode({ classes, step, operands }) {
  const all = classes.flatMap((c) => c.methods.map((m) => ({ ...m, className: c.name, key: c.name + '.' + m.name + m.descriptor })));
  const running = step && all.find((m) => m.className === step.className && m.name === step.method && m.descriptor === step.descriptor);
  const [picked, setPicked] = useState(null);
  const [selected, setSelected] = useState(null);
  const [done, setDone] = useState(0); // how many instructions of this step have been run
  const pointer = useRef(null);

  const micro = operands?.micro || [];
  useEffect(() => {
    setPicked(null);
    setSelected(null);
    setDone(0);
  }, [step?.index]);
  useEffect(() => {
    const onKey = (e) => {
      if (['INPUT', 'TEXTAREA', 'SELECT'].includes(e.target.tagName)) return;
      if (e.key === 'ArrowDown') setDone((d) => Math.min(micro.length, d + 1));
      else if (e.key === 'ArrowUp') setDone((d) => Math.max(0, d - 1));
      else return;
      setSelected(null);
      e.preventDefault();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [micro.length]);

  const shown = all.find((m) => m.key === picked) || running || all.find((m) => m.name === 'main') || all[0];
  useEffect(() => {
    pointer.current?.scrollIntoView({ block: 'nearest' });
  }, [step?.index, shown?.key, done]);

  if (!shown) {
    return <p className="hint">Run a program to see its bytecode and operand stack.</p>;
  }
  const isRunning = running && shown.key === running.key;
  const count = Math.min(done, micro.length);
  const justRan = count > 0 ? micro[count - 1] : null;
  const stack = justRan ? justRan.stack : operands?.start || [];
  const nextOffset = !isRunning ? null : count < micro.length ? micro[count].offset : micro.length === 0 ? step.codeIndex : null;
  const ran = new Set(isRunning ? micro.slice(0, count).map((m) => m.offset) : []);
  const focus = selected ?? (isRunning ? (justRan ? justRan.offset : nextOffset) : null);
  const focused = shown.instructions.find((i) => i.offset === focus);
  const move = (by) => {
    setSelected(null);
    setPicked(null);
    setDone(Math.max(0, Math.min(micro.length, count + by)));
  };

  return (
    <div className="bytecode">
      {step && operands && (
        <div className="operand">
          <div className="operand-head">
            <b>Operand stack</b>
            <span className="spacer" />
            <button className="small" onClick={() => move(-1)} disabled={count === 0} title="Undo one instruction (up arrow)">◀</button>
            <span className="muted small">
              instruction {count} of {micro.length}
            </span>
            <button className="small" onClick={() => move(1)} disabled={count === micro.length} title="Run one instruction (down arrow)">▶</button>
          </div>
          <div className="pile">
            {stack.length === 0 && <span className="muted">empty</span>}
            {stack.map((value, i) => (
              <span key={i} className={'slot' + (i === stack.length - 1 ? ' top' : '')}>
                {value}
              </span>
            ))}
            {stack.length > 0 && <span className="muted small">← top</span>}
          </div>
          <div className="operand-note">
            {justRan ? (
              <>
                <code>{justRan.text.split(' ')[0]}</code> {justRan.note}
              </>
            ) : micro.length > 0 ? (
              'This is the stack before the step runs. Press ▶ to run its instructions one at a time.'
            ) : (
              'No instructions run in this step.'
            )}
          </div>
          {!operands.complete && <div className="hint">The tool could not follow every instruction of this step, so some are not shown.</div>}
        </div>
      )}
      <select value={shown.key} onChange={(e) => setPicked(e.target.value)} aria-label="Method">
        {all.map((m) => (
          <option key={m.key} value={m.key}>
            {m.className}.{m.name === '<init>' ? 'constructor' : m.name === '<clinit>' ? 'static init' : m.name}
            {m.descriptor}
          </option>
        ))}
      </select>
      <div className="signature">{shown.header}</div>
      <div className="meaning">
        {focused ? (
          <>
            <code>{focused.text.split(' ')[0]}</code> {explain(focused.text) || 'No description for this instruction yet.'}
          </>
        ) : (
          'Click an instruction to see what it does.'
        )}
      </div>
      <ol className="instructions">
        {shown.instructions.map((i) => {
          const onLine = isRunning && i.line === step.line;
          const next = i.offset === nextOffset;
          return (
            <li
              key={i.offset}
              ref={next || (nextOffset == null && justRan?.offset === i.offset) ? pointer : null}
              className={(onLine ? 'on-line ' : '') + (next ? 'next ' : '') + (ran.has(i.offset) ? 'ran ' : '') + (i.offset === selected ? 'selected' : '')}
              onClick={() => setSelected(i.offset)}
              title={explain(i.text)}
            >
              <span className="arrow">{next ? '▶' : ran.has(i.offset) ? '✓' : ''}</span>
              <span className="offset">{i.offset}</span>
              <span className="text">{i.text}</span>
              <span className="line">{i.line > 0 ? 'line ' + i.line : ''}</span>
            </li>
          );
        })}
      </ol>
    </div>
  );
}
