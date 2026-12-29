// The static demo (GitHub Pages) has no server. It replays recordings of the built-in samples
// and keeps saved programs and history in memory for the visit.
const same = (a, b) => a.replace(/\s+$/gm, '').trim() === b.replace(/\s+$/gm, '').trim();
const file = async (name) => {
  const response = await fetch('demo/' + name + '.json');
  if (!response.ok) throw new Error('The demo recording "' + name + '" could not be loaded.');
  return response.json();
};
const ONLY_SAMPLES = 'This online demo replays recordings of the sample programs, so it cannot run or analyse changed code. '
  + 'Load a sample from the menu, or download the full version from GitHub to use your own programs.';

let samples = null;
const programs = [];
const history = [];
let nextId = 1;

async function recording(source) {
  samples = samples || await file('samples');
  const sample = samples.find((s) => same(s.source, source));
  if (!sample) throw new Error(ONLY_SAMPLES);
  return file(sample.id);
}

export const demoApi = {
  info: () => file('info'),
  samples: async () => (samples = samples || await file('samples')),
  trace: async (title, source) => {
    const { trace } = await recording(source);
    const run = { id: nextId++, title, source, status: trace.status, stepCount: trace.steps.length, durationMs: trace.durationMs,
      outputPreview: trace.stdout.trim().slice(0, 500), ranAt: new Date().toISOString(), quizRight: null, quizAsked: null };
    history.unshift(run);
    return { ...trace, runId: String(run.id) };
  },
  complexity: async (source) => (await recording(source)).complexity,
  saveQuizScore: async (runId, right, asked) => {
    const run = history.find((h) => String(h.id) === String(runId));
    if (run) Object.assign(run, { quizRight: right, quizAsked: asked });
    return run;
  },
  programs: async () => [...programs],
  saveProgram: async (id, title, source) => {
    let program = programs.find((p) => p.id === id);
    if (!program) {
      program = { id: nextId++ };
      programs.unshift(program);
    }
    return Object.assign(program, { title, source, updatedAt: new Date().toISOString() });
  },
  deleteProgram: async (id) => {
    const at = programs.findIndex((p) => p.id === id);
    if (at >= 0) programs.splice(at, 1);
    return null;
  },
  history: async () => [...history],
  clearHistory: async () => {
    history.length = 0;
    return null;
  },
};
