import React, { useEffect, useRef } from 'react';

/** Edit mode: a textarea with line numbers. Trace mode: the same code with the running line marked. */
export default function CodePanel({ source, onChange, step, previous, problems, tracing }) {
  const lines = source.split('\n');
  const current = useRef(null);
  useEffect(() => {
    current.current?.scrollIntoView({ block: 'nearest' });
  }, [step?.index]);

  const errorLines = new Set(problems.map((p) => p.line));
  if (!tracing) {
    const onKeyDown = (e) => {
      if (e.key === 'Tab') {
        e.preventDefault();
        const t = e.target;
        const at = t.selectionStart;
        onChange(source.slice(0, at) + '    ' + source.slice(t.selectionEnd));
        requestAnimationFrame(() => t.setSelectionRange(at + 4, at + 4));
      }
    };
    return (
      <div className="code edit">
        <div className="gutter">
          {lines.map((_, i) => (
            <div key={i} className={errorLines.has(i + 1) ? 'bad' : ''}>
              {i + 1}
            </div>
          ))}
        </div>
        <textarea
          value={source}
          onChange={(e) => onChange(e.target.value)}
          onKeyDown={onKeyDown}
          rows={lines.length + 1}
          cols={Math.max(40, ...lines.map((l) => l.length + 2))}
          wrap="off"
          spellCheck={false}
          aria-label="Java source code"
        />
      </div>
    );
  }
  const waiting = new Set(step.frames.slice(0, -1).map((f) => f.line));
  const ran = previous && previous.line > 0 && previous.line !== step.line ? previous.line : -1;
  return (
    <div className="code view">
      {lines.map((text, i) => {
        const n = i + 1;
        const cls = n === step.line ? 'current' : n === ran ? 'ran' : waiting.has(n) ? 'waiting' : '';
        return (
          <div key={n} className={'row ' + cls} ref={n === step.line ? current : null}>
            <span className="num">{n}</span>
            <span className="mark">{n === step.line ? '▶' : n === ran ? '✓' : waiting.has(n) ? '↳' : ''}</span>
            <span className="text">{text || ' '}</span>
          </div>
        );
      })}
    </div>
  );
}
