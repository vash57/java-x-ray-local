import React, { useCallback, useEffect, useRef, useState } from 'react';
import { api, DEMO } from './api.js';
import Bytecode from './Bytecode.jsx';
import CodePanel from './CodePanel.jsx';
import ComplexityView from './ComplexityView.jsx';
import Memory from './Memory.jsx';
import { applyTheme, storedTheme, watchSystem } from './theme.js';
import Quiz from './Quiz.jsx';
import { makeQuestion } from './quiz.js';

const STARTER = `public class Main {
    public static void main(String[] args) {
        int a = 5;
        int b = 7;
        System.out.println(a + b);
    }
}
`;
const LABEL = { START: 'Start', LINE: 'Line', CALL: 'Call', RETURN: 'Return', EXCEPTION: 'Exception', END: 'End' };
const when = (iso) => new Date(iso).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' });

export default function App() {
  const [source, setSource] = useState(STARTER);
  const [title, setTitle] = useState('My program');
  const [savedId, setSavedId] = useState(null);
  const [stdin, setStdin] = useState('');
  const [samples, setSamples] = useState([]);
  const [programs, setPrograms] = useState([]);
  const [history, setHistory] = useState([]);
  const [info, setInfo] = useState(null);
  const [trace, setTrace] = useState(null);
  const [index, setIndex] = useState(0);
  const [playing, setPlaying] = useState(false);
  const [speed, setSpeed] = useState(1);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [tab, setTab] = useState('bytecode');
  const [inline, setInline] = useState(true);
  const [quizOn, setQuizOn] = useState(false);
  const [question, setQuestion] = useState(null);
  const [score, setScore] = useState({ right: 0, asked: 0 });
  const answered = useRef(new Set()); // steps whose question has been asked already
  const [view, setView] = useState('run'); // 'run' = step-by-step execution, 'complexity' = complexity analysis
  const [report, setReport] = useState(null);
  const [reportSource, setReportSource] = useState('');
  const [analysing, setAnalysing] = useState(false);
  const [selected, setSelected] = useState(null); // id of the finding whose lines are highlighted
  const [focus, setFocus] = useState(null); // lines to show when no finding is selected
  const [cxEditing, setCxEditing] = useState(false);
  const [theme, setTheme] = useState(storedTheme);

  useEffect(() => {
    applyTheme(theme);
    return theme === 'auto' ? watchSystem(() => applyTheme('auto')) : undefined;
  }, [theme]);

  const steps = trace?.steps || [];
  const tracing = steps.length > 0;
  const step = tracing ? steps[index] : null;
  const previous = tracing && index > 0 ? steps[index - 1] : null;
  const last = steps.length - 1;

  const guard = useCallback(async (work) => {
    setError('');
    try {
      return await work();
    } catch (e) {
      setError(e.message);
      return undefined;
    }
  }, []);
  const refreshLists = useCallback(
    () => guard(async () => {
      const [p, h] = await Promise.all([api.programs(), api.history()]);
      setPrograms(p);
      setHistory(h);
    }),
    [guard],
  );

  useEffect(() => {
    guard(async () => {
      const [s, i] = await Promise.all([api.samples(), api.info()]);
      setSamples(s);
      setInfo(i);
    });
    refreshLists();
  }, [guard, refreshLists]);

  const go = useCallback((to) => setIndex((now) => Math.max(0, Math.min(last, typeof to === 'function' ? to(now) : to))), [last]);

  // Next and Play go through here, so that quiz mode can ask its question first.
  const advance = useCallback(() => {
    if (question) return;
    if (quizOn && index < last && !answered.current.has(index)) {
      const q = makeQuestion(trace, index, source);
      if (q) {
        setPlaying(false);
        setQuestion(q);
        return;
      }
    }
    go(index + 1);
  }, [question, quizOn, index, last, trace, source, go]);
  const leaveQuestion = () => {
    answered.current.add(index);
    setQuestion(null);
    go(index + 1);
  };
  useEffect(() => setQuestion(null), [index, quizOn]);
  const recordAnswer = async (right) => {
    const now = { right: score.right + (right ? 1 : 0), asked: score.asked + 1 };
    setScore(now);
    if (trace.runId) {
      await guard(() => api.saveQuizScore(trace.runId, now.right, now.asked));
      refreshLists();
    }
  };

  useEffect(() => {
    if (!playing) return undefined;
    if (index >= last) {
      setPlaying(false);
      return undefined;
    }
    const timer = setTimeout(advance, 1100 / speed);
    return () => clearTimeout(timer);
  }, [playing, index, last, speed, advance]);

  useEffect(() => {
    const onKey = (e) => {
      if (view !== 'run' || !tracing || ['INPUT', 'TEXTAREA', 'SELECT', 'BUTTON'].includes(e.target.tagName)) return;
      if (e.key === 'ArrowRight') advance();
      else if (e.key === 'ArrowLeft') go((i) => i - 1);
      else if (e.key === ' ') setPlaying((p) => !p);
      else return;
      e.preventDefault();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [view, tracing, go, advance]);

  const analyse = useCallback(async (text) => {
    setAnalysing(true);
    setNotice('');
    const result = await guard(() => api.complexity(text));
    setAnalysing(false);
    if (result) {
      setReport(result);
      setReportSource(text);
      setCxEditing(result.status === 'COMPILE_ERROR'); // keep the editor open so the error can be fixed
      setFocus(null);
      // start with the finding that decides the time complexity, so the code lights up straight away
      const main = result.findings.find((f) => f.dominant && f.section === 'time');
      setSelected(main ? main.id : null);
    }
  }, [guard]);
  const stale = !!report && reportSource !== source;
  const openView = (next) => {
    setView(next);
    setError('');
    if (next === 'complexity' && (!report || stale)) analyse(source);
  };

  const load = (newTitle, newSource, id = null) => {
    const text = newSource.endsWith('\n') ? newSource : newSource + '\n';
    setTitle(newTitle);
    setSource(text);
    setSavedId(id);
    setTrace(null);
    setPlaying(false);
    setNotice('');
    setReport(null);
    setSelected(null);
    setCxEditing(false);
    if (view === 'complexity') analyse(text);
  };
  const edit = (text) => {
    setSource(text);
    if (trace) {
      setTrace(null);
      setPlaying(false);
    }
  };
  const run = async () => {
    setBusy(true);
    setPlaying(false);
    setNotice('');
    const result = await guard(() => api.trace(title, source, stdin));
    setBusy(false);
    if (result) {
      setTrace(result);
      setIndex(0);
      setScore({ right: 0, asked: 0 });
      answered.current = new Set();
      refreshLists();
    }
  };
  const save = async () => {
    const saved = await guard(() => api.saveProgram(savedId, title, source));
    if (saved) {
      setSavedId(saved.id);
      setNotice('Saved "' + saved.title + '".');
      setTab('saved');
      refreshLists();
    }
  };
  const remove = async (id) => {
    await guard(() => api.deleteProgram(id));
    if (id === savedId) setSavedId(null);
    refreshLists();
  };

  const output = step ? trace.stdout.slice(0, step.outLen) : trace?.stdout || '';
  const errors = step ? trace.stderr.slice(0, step.errLen) : trace?.stderr || '';
  const loaded = tracing ? trace.classLoads.filter((c) => c.step <= index) : [];

  const complexity = view === 'complexity';
  const basics = samples.filter((s) => !s.id.startsWith('cx-'));
  const growth = samples.filter((s) => s.id.startsWith('cx-'));
  const finding = report?.findings?.find((f) => f.id === selected);
  // clicking a line selects the smallest finding that covers it
  const selectLine = (n) => {
    const covering = (report?.findings || []).filter((f) => f.lines.includes(n) || (n >= f.from && n <= f.to));
    covering.sort((a, b) => (a.to - a.from) - (b.to - b.from) || (a.section === 'time' ? -1 : 1));
    setSelected(covering.length ? covering[0].id : null);
    setFocus(null);
  };
  const showMarks = complexity && report && !cxEditing && !stale;
  const marks = !showMarks ? null
    : finding ? { from: finding.from, to: finding.to, lines: finding.lines, onLine: selectLine }
      : { from: focus?.from, to: focus?.to, lines: [], onLine: selectLine };
  const problems = complexity ? (stale ? [] : report?.problems || []) : trace?.problems || [];
  const nextTheme = { auto: 'light', light: 'dark', dark: 'auto' }[theme];

  return (
    <div className={'app' + (complexity ? ' complexity' : '')}>
      <header>
        <h1>
          <span className="logo" aria-hidden="true">X</span>
          Java X-Ray <span>Local</span>
        </h1>
        <div className="segmented" role="group" aria-label="What to do with the program">
          <button className={!complexity ? 'on' : ''} onClick={() => openView('run')}>Execution</button>
          <button className={complexity ? 'on' : ''} onClick={() => openView('complexity')}>Complexity</button>
        </div>
        <span className="divider" />
        <select value="" onChange={(e) => { const s = samples.find((x) => x.id === e.target.value); if (s) load(s.title, s.source); }} aria-label="Load a sample program">
          <option value="">Load a sample…</option>
          <optgroup label="Java basics">
            {basics.map((s) => <option key={s.id} value={s.id}>{s.title}</option>)}
          </optgroup>
          <optgroup label="Complexity">
            {growth.map((s) => <option key={s.id} value={s.id}>{s.title.replace('Complexity: ', '')}</option>)}
          </optgroup>
        </select>
        <input className="title" value={title} onChange={(e) => setTitle(e.target.value)} maxLength={120} aria-label="Program title" />
        <button onClick={save}>{savedId ? 'Save changes' : 'Save'}</button>
        {complexity ? (
          <button className="primary" onClick={() => analyse(source)} disabled={analysing}>
            {analysing ? 'Analysing…' : 'Analyse complexity'}
          </button>
        ) : (
          <button className="primary" onClick={run} disabled={busy}>
            {busy ? 'Running…' : '▶ Run and visualise'}
          </button>
        )}
        <span className="spacer" />
        {info && <span className="muted small env">JDK {info.javaVersion} · up to {info.limits.maxSteps} steps · database: {info.database}</span>}
        <button className="small theme" onClick={() => setTheme(nextTheme)} title={'Theme: ' + theme + '. Click for ' + nextTheme + '.'} aria-label={'Theme: ' + theme + '. Switch to ' + nextTheme}>
          {theme === 'auto' ? '◐ Auto' : theme === 'light' ? '☀ Light' : '☾ Dark'}
        </button>
      </header>

      {DEMO && (
        <div className="banner demo">
          <b>Online demo.</b> The sample programs are replayed from recordings, so your own code cannot be run here.{' '}
          <a href="https://github.com/vash57/java-x-ray-local" target="_blank" rel="noreferrer">Get the full version on GitHub</a> to run it on your own computer.
        </div>
      )}
      {error && <div className="banner error" role="alert">{error}</div>}
      {notice && <div className="banner ok">{notice}</div>}
      {!complexity && trace && trace.status !== 'OK' && <div className={'banner ' + (trace.status === 'LIMIT_REACHED' ? 'warn' : 'error')}>{trace.message}</div>}

      <main>
        <section className="panel left">
          <div className="panel-head">
            <h2>Source code</h2>
            {complexity ? (
              showMarks ? <button className="small" onClick={() => setCxEditing(true)}>Edit code</button> : <span className="muted small">edit, then analyse</span>
            ) : tracing ? <button className="small" onClick={() => { setTrace(null); setPlaying(false); }}>Edit code</button> : <span className="muted small">edit, then run</span>}
          </div>
          <CodePanel source={source} onChange={edit} step={step} previous={previous} problems={problems} tracing={!complexity && tracing} marks={marks} />
          {complexity && showMarks && (
            <div className="code-legend">
              {finding ? <><span className="swatch key" /> key lines <span className="swatch inside" /> the whole construct · click a line to select what covers it</> : 'Click a line, or a card on the right, to see what it contributes.'}
            </div>
          )}
          {complexity ? null : (<>
          {trace?.problems.length > 0 && (
            <ul className="problems">
              {trace.problems.map((p, i) => (
                <li key={i}>
                  <b>Line {p.line}:</b> {p.message}
                  {p.hint && <div className="hint">{p.hint}</div>}
                </li>
              ))}
            </ul>
          )}
          <div className="panel-head">
            <h2>Console output</h2>
          </div>
          <pre className="console">
            {output}
            {errors && <span className="stderr">{errors}</span>}
            {!output && !errors && <span className="muted">{tracing ? 'Nothing printed yet.' : 'Output appears here.'}</span>}
          </pre>
          <label className="stdin">
            <span>Keyboard input for Scanner (optional)</span>
            <textarea rows={2} value={stdin} onChange={(e) => setStdin(e.target.value)} placeholder="Typed before the run, one value per line" spellCheck={false} />
          </label>
          </>)}
        </section>

        {complexity && (
          <section className="panel wide">
            <div className="panel-head">
              <h2>Complexity analysis</h2>
              <span className="muted small">estimated from the source code · nothing is run</span>
            </div>
            <ComplexityView report={report} busy={analysing} stale={stale} onAnalyse={() => analyse(source)} selected={selected}
              onSelect={(id) => { setSelected(id); setFocus(null); setCxEditing(false); }}
              onShowLine={(from, to) => { setSelected(null); setFocus({ from, to: to || from }); setCxEditing(false); }} />
          </section>
        )}

        {!complexity && (<>
        <section className="panel middle">
          {!tracing ? (
            <div className="welcome">
              <h2>See inside a Java program</h2>
              <p>Pick a sample or type a small program on the left, then press <b>Run and visualise</b>.</p>
              <ol>
                <li><b>javac</b> compiles your source into bytecode (.class files).</li>
                <li><b>javap -c</b> lists that bytecode, shown on the right.</li>
                <li>The program runs in its own JVM while a debugger records the stack and heap before every line.</li>
                <li>You replay the recording with Play, Pause, Next and Previous.</li>
              </ol>
              <p>To see how the program's time and memory grow with its input, switch to <b>Complexity</b> at the top.</p>
            </div>
          ) : (
            <>
              <div className="controls">
                <button onClick={() => go(0)} disabled={index === 0} title="First step">⏮</button>
                <button onClick={() => go((i) => i - 1)} disabled={index === 0} title="Previous (left arrow)">◀ Previous</button>
                <button className="primary" onClick={() => { if (index >= last) setIndex(0); setPlaying(!playing); }} title="Play or pause (space)">
                  {playing ? '⏸ Pause' : '▶ Play'}
                </button>
                <button onClick={advance} disabled={index === last || !!question} title="Next (right arrow)">Next ▶</button>
                <button onClick={() => go(last)} disabled={index === last} title="Last step">⏭</button>
                <label className="speed">
                  Speed
                  <select value={speed} onChange={(e) => setSpeed(Number(e.target.value))}>
                    <option value={0.5}>slow</option>
                    <option value={1}>normal</option>
                    <option value={2.5}>fast</option>
                  </select>
                </label>
                <label className="check">
                  <input type="checkbox" checked={!inline} onChange={(e) => setInline(!e.target.checked)} /> Strings as heap objects
                </label>
                <label className="check" title="Before a step is shown, predict what it will do">
                  <input type="checkbox" checked={quizOn} onChange={(e) => setQuizOn(e.target.checked)} /> Quiz mode
                </label>
                {quizOn && <span className="score">{score.right} of {score.asked} correct</span>}
              </div>
              <div className="scrub">
                <input type="range" min={0} max={last} value={index} onChange={(e) => { setPlaying(false); go(Number(e.target.value)); }} aria-label="Step" />
                <span>
                  Step {index + 1} of {steps.length}
                </span>
              </div>
              <div className={'explain ' + step.type.toLowerCase()}>
                <span className="badge">{LABEL[step.type]}</span>
                <p>{step.explanation}</p>
                {step.changes.length > 0 && (
                  <ul>
                    {step.changes.map((c, i) => (
                      <li key={i}>{c}</li>
                    ))}
                  </ul>
                )}
              </div>
              {question && (
                <Quiz key={index} question={question} onResult={recordAnswer} onContinue={leaveQuestion} />
              )}
              <Memory step={step} previous={previous} inline={inline} />
            </>
          )}
        </section>

        <section className="panel right">
          <nav className="tabs">
            {[['bytecode', 'Bytecode'], ['classes', 'Classes'], ['saved', `Saved (${programs.length})`], ['history', 'History']].map(([id, name]) => (
              <button key={id} className={tab === id ? 'on' : ''} onClick={() => setTab(id)}>
                {name}
              </button>
            ))}
          </nav>
          <div className="tab-body">
            {tab === 'bytecode' && <Bytecode classes={trace?.classes || []} step={step} operands={tracing ? trace.operands[index] : null} />}
            {tab === 'classes' && (
              <div className="classes">
                <p className="hint">A class is loaded the first time the program needs it. The class loader reads the .class file, the JVM checks it, and then its static fields are set up.</p>
                {!tracing && <p className="muted">Run a program to see its classes load.</p>}
                {loaded.map((c) => (
                  <div key={c.className} className="class-load">
                    <b>{c.className}</b>
                    <span>loaded by {c.loader}</span>
                    <button className="small" onClick={() => go(c.step)}>step {c.step + 1}</button>
                  </div>
                ))}
                {tracing && <p className="muted small">Library classes such as String and System are loaded by the bootstrap class loader before your program starts.</p>}
              </div>
            )}
            {tab === 'saved' && (
              <div className="list">
                {programs.length === 0 && <p className="muted">No saved programs yet. Press Save to keep the current one.</p>}
                {programs.map((p) => (
                  <div key={p.id} className={'item' + (p.id === savedId ? ' on' : '')}>
                    <div>
                      <b>{p.title}</b>
                      <div className="muted small">{when(p.updatedAt)}</div>
                    </div>
                    <button className="small" onClick={() => load(p.title, p.source, p.id)}>Open</button>
                    <button className="small danger" onClick={() => remove(p.id)}>Delete</button>
                  </div>
                ))}
              </div>
            )}
            {tab === 'history' && (
              <div className="list">
                {history.length === 0 && <p className="muted">Every run is recorded here.</p>}
                {history.length > 0 && <button className="small" onClick={async () => { await guard(api.clearHistory); refreshLists(); }}>Clear history</button>}
                {history.map((h) => (
                  <div key={h.id} className="item">
                    <div>
                      <b>{h.title}</b> <span className={'status ' + h.status}>{h.status.replace('_', ' ').toLowerCase()}</span>
                      <div className="muted small">{when(h.ranAt)} · {h.stepCount} steps · {h.durationMs} ms{h.quizAsked != null && ` · quiz ${h.quizRight} of ${h.quizAsked}`}</div>
                      {h.outputPreview && <div className="preview">{h.outputPreview}</div>}
                    </div>
                    <button className="small" onClick={() => load(h.title, h.source)}>Open</button>
                  </div>
                ))}
              </div>
            )}
          </div>
        </section>
        </>)}
      </main>
    </div>
  );
}
