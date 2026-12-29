import { demoApi } from './demoApi.js';

// All calls go to the local Spring Boot server.
async function call(path, options = {}, withResponse = false) {
  let response;
  try {
    response = await fetch('/api' + path, { headers: { 'Content-Type': 'application/json' }, ...options });
  } catch {
    throw new Error('Cannot reach the backend. Is Spring Boot running on port 8080?');
  }
  if (!response.ok) {
    let message = response.statusText || 'Request failed (' + response.status + ')';
    try {
      message = (await response.json()).message || message;
    } catch {
      // no JSON body
    }
    throw new Error(message);
  }
  const body = response.status === 204 ? null : await response.json();
  return withResponse ? { body, response } : body;
}

const json = (method, body) => ({ method, body: JSON.stringify(body) });

const liveApi = {
  info: () => call('/info'),
  samples: () => call('/samples'),
  // the server also says which history record this run became, so that a quiz score can be attached to it
  trace: async (title, source, stdin) => {
    const { body, response } = await call('/trace', json('POST', { title, source, stdin }), true);
    return { ...body, runId: response.headers.get('X-Run-Id') };
  },
  saveQuizScore: (runId, right, asked) => call('/history/' + runId + '/quiz', json('PUT', { right, asked })),
  programs: () => call('/programs'),
  saveProgram: (id, title, source) =>
    id ? call('/programs/' + id, json('PUT', { title, source })) : call('/programs', json('POST', { title, source })),
  deleteProgram: (id) => call('/programs/' + id, { method: 'DELETE' }),
  history: () => call('/history'),
  clearHistory: () => call('/history', { method: 'DELETE' }),
  complexity: (source) => call('/complexity', json('POST', { source })),
};

/** True in the static build for GitHub Pages, which has no server behind it. */
export const DEMO = import.meta.env.MODE === 'demo';
export const api = DEMO ? demoApi : liveApi;
