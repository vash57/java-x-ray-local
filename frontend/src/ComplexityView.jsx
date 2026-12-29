import React, { useState } from 'react';
import GrowthChart from './GrowthChart.jsx';

/** Turns `code` written between backticks into code elements. */
export function Rich({ text }) {
  if (!text) return null;
  return text.split('`').map((part, i) => (i % 2 ? <code key={i}>{part}</code> : <React.Fragment key={i}>{part}</React.Fragment>));
}

const lineText = (f) => (f.from !== f.to ? 'Lines ' + f.from + '–' + f.to : f.lines.length > 1 ? 'Lines ' + f.lines.join(', ') : 'Line ' + f.from);
const KIND = {
  loop: 'Loop', nested: 'Nested loops', sequential: 'Sequential loops', recursion: 'Recursion', call: 'Method call', library: 'Library call',
  array: 'Array', collection: 'Collection', object: 'Objects', string: 'String', stack: 'Call stack', input: 'Input data', variables: 'Variables',
};

function Stat({ title, order, note, unknown }) {
  return (
    <div className={'stat' + (order ? '' : ' unknown')}>
      <div className="stat-title">{title}</div>
      <div className="stat-value">{order ? order.label : 'Not determined'}</div>
      <div className="stat-note">{order ? order.name + (note ? ' · ' + note : '') : unknown}</div>
    </div>
  );
}

function FindingCard({ finding, selected, onSelect }) {
  return (
    <button type="button" className={'finding' + (selected ? ' selected' : '') + (finding.dominant ? ' dominant' : '')} onClick={() => onSelect(selected ? null : finding.id)} aria-pressed={selected}>
      <div className="finding-head">
        <span className={'order' + (finding.order ? '' : ' unknown')}>{finding.order ? finding.order.label : 'unknown'}</span>
        <span className="finding-title"><Rich text={finding.title} /></span>
      </div>
      <div className="finding-meta">
        <span className="tag">{KIND[finding.kind] || finding.kind}</span>
        {finding.pattern && finding.pattern !== KIND[finding.kind] && <span className="tag">{finding.pattern}</span>}
        <span className="tag">{lineText(finding)}</span>
        <span className={'tag confidence ' + finding.confidence}>{finding.confidence} confidence</span>
        {finding.dominant && <span className="tag accent">decides the result</span>}
      </div>
      <p><Rich text={finding.explanation} /></p>
      {finding.assumption && <p className="assumption"><b>Assumption:</b> <Rich text={finding.assumption} /></p>}
    </button>
  );
}

function Empty({ title, children }) {
  return (
    <div className="empty">
      <h3>{title}</h3>
      <p>{children}</p>
    </div>
  );
}

export default function ComplexityView({ report, busy, stale, onAnalyse, selected, onSelect, onShowLine }) {
  const [tab, setTab] = useState('time');

  if (!report) {
    return (
      <div className="cx">
        <div className="cx-intro">
          <h2>How does this program grow?</h2>
          <p>
            Complexity analysis reads your code without running it and estimates how the <b>number of steps</b> (time) and the <b>extra memory</b> (space)
            grow as the input gets bigger. The answer is written in Big-O notation, such as O(n) or O(n²).
          </p>
          <ol>
            <li>It finds every loop and works out how many rounds it runs.</li>
            <li>It finds methods that call themselves and counts the calls.</li>
            <li>It finds arrays, collections and objects that take memory.</li>
            <li>It combines them: loops inside loops multiply, loops after loops add.</li>
          </ol>
          <button className="primary" onClick={onAnalyse} disabled={busy}>{busy ? 'Analysing…' : 'Analyse complexity'}</button>
          <p className="muted small">Try one of the "Complexity" samples from the menu at the top to see the common classes.</p>
        </div>
      </div>
    );
  }
  if (report.status === 'COMPILE_ERROR') {
    return (
      <div className="cx">
        <div className="callout error">
          <h3>The program does not compile yet</h3>
          <p>{report.message}</p>
          <ul>
            {report.problems.map((p, i) => (
              <li key={i}>
                <button type="button" className="link" onClick={() => onShowLine(p.line)}>Line {p.line}</button>: {p.message}
                {p.hint && <div className="hint">{p.hint}</div>}
              </li>
            ))}
          </ul>
        </div>
      </div>
    );
  }

  const s = report.summary;
  const time = report.findings.filter((f) => f.section === 'time');
  const aux = report.findings.filter((f) => f.section === 'space' && f.auxiliary);
  const input = report.findings.filter((f) => f.section === 'space' && !f.auxiliary);
  const list = (items) => items.map((f) => <FindingCard key={f.id} finding={f} selected={selected === f.id} onSelect={onSelect} />);
  const tabs = [['time', 'Time', time.length], ['space', 'Space', aux.length + input.length], ['growth', 'Growth chart', null], ['notes', 'Methods and notes', null]];

  return (
    <div className="cx">
      {stale && (
        <div className="callout warn row">
          <span>The code has changed since this analysis.</span>
          <button className="small" onClick={onAnalyse} disabled={busy}>{busy ? 'Analysing…' : 'Analyse again'}</button>
        </div>
      )}
      <div className="stats">
        <Stat title="Time complexity" order={s.time} unknown="See the reasons below" />
        <Stat title="Auxiliary space" order={s.auxSpace} note="extra memory" unknown="Depends on the unknown parts" />
        <Stat title="Total space" order={s.totalSpace} note="input + extra" unknown="Depends on the unknown parts" />
        <div className={'stat confidence ' + s.confidence}>
          <div className="stat-title">Confidence</div>
          <div className="stat-value">{s.confidence}</div>
          <div className="stat-note">{s.confidence === 'High' ? 'Only well-known patterns' : s.confidence === 'Medium' ? 'Some assumptions were needed' : 'Parts could not be analysed'}</div>
        </div>
      </div>
      <div className="facts">
        <span><b>{s.loops}</b> loop{s.loops === 1 ? '' : 's'}{s.maxLoopDepth > 1 ? ', nested ' + s.maxLoopDepth + ' deep' : ''}</span>
        <span><b>{s.recursiveCalls}</b> recursive call{s.recursiveCalls === 1 ? '' : 's'}</span>
        <span><b>{s.allocations}</b> memory allocation{s.allocations === 1 ? '' : 's'}</span>
        <span><b>{report.methods.length}</b> method{report.methods.length === 1 ? '' : 's'}</span>
      </div>
      {s.undetermined.length > 0 && (
        <div className="callout warn">
          <h3>The time complexity could not be determined reliably</h3>
          <p>No result is shown rather than a possibly wrong one. The parts that were recognised are still explained below.</p>
          <ul>{s.undetermined.map((u, i) => <li key={i}><Rich text={u} /></li>)}</ul>
        </div>
      )}

      <nav className="tabs sub" role="tablist">
        {tabs.map(([id, name, n]) => (
          <button key={id} role="tab" aria-selected={tab === id} className={tab === id ? 'on' : ''} onClick={() => setTab(id)}>
            {name}{n !== null && <span className="count">{n}</span>}
          </button>
        ))}
      </nav>

      {tab === 'time' && (
        <div className="cx-body">
          <p className="lead">Select a card to highlight its lines in the code. Costs of loops inside each other are <b>multiplied</b>; costs of things that happen one after another are <b>added</b>, and only the biggest one is kept.</p>
          {time.length === 0 && <Empty title="No loops or recursion">Every statement runs a fixed number of times, so the running time does not depend on any input: O(1).</Empty>}
          {list(time)}
        </div>
      )}
      {tab === 'space' && (
        <div className="cx-body">
          <p className="lead"><b>Auxiliary space</b> is the extra memory the code asks for while it works. <b>Total space</b> is that plus the memory of the input it was given.</p>
          <h3 className="group">Auxiliary space: {s.auxSpace ? s.auxSpace.label : 'not determined'}</h3>
          {aux.length === 0 && <Empty title="No extra memory">The code creates no arrays, collections or objects and does not recurse.</Empty>}
          {list(aux)}
          <h3 className="group">Input data, counted in total space only: {s.totalSpace ? s.totalSpace.label : 'not determined'} in total</h3>
          {input.length === 0 && <Empty title="No input data found">Nothing in the code looks like a data set that could grow, so total space equals auxiliary space.</Empty>}
          {list(input)}
        </div>
      )}
      {tab === 'growth' && (
        <div className="cx-body">
          <p className="lead">How fast each complexity class grows. {s.time ? <>This code's time complexity, <b>{s.time.label}</b>, is the highlighted curve.</> : 'The time complexity of this code is not known, so no curve is highlighted for it.'}</p>
          <GrowthChart time={s.time} space={s.auxSpace} />
        </div>
      )}
      {tab === 'notes' && (
        <div className="cx-body">
          <h3 className="group">Methods</h3>
          <table className="methods">
            <thead><tr><th>Method</th><th>Lines</th><th>Time</th><th>Auxiliary space</th><th /></tr></thead>
            <tbody>
              {report.methods.map((m) => (
                <tr key={m.name}>
                  <td><button type="button" className="link mono" onClick={() => onShowLine(m.line, m.to)}>{m.name}()</button></td>
                  <td>{m.line}–{m.to}</td>
                  <td className="mono">{m.time.label}</td>
                  <td className="mono">{m.space.label}</td>
                  <td>{m.recursive && <span className="tag">recursive</span>} {!m.called && <span className="tag">never called</span>}</td>
                </tr>
              ))}
            </tbody>
          </table>
          {s.undetermined.length > 0 && <p className="muted small">Results for methods are lower bounds where a part could not be analysed.</p>}
          <h3 className="group">Observations</h3>
          {s.observations.length === 0 ? <p className="muted">Nothing unusual.</p> : <ul className="notes">{s.observations.map((o, i) => <li key={i}><Rich text={o} /></li>)}</ul>}
          <h3 className="group">Assumptions</h3>
          <ul className="notes">{s.assumptions.map((o, i) => <li key={i}><Rich text={o} /></li>)}</ul>
          <p className="muted small">This is a static estimate made by recognising common code shapes. It is a learning aid, not a proof.</p>
        </div>
      )}
    </div>
  );
}
