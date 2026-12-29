// Records every built-in sample (trace and complexity report) from a running backend,
// so that the static demo on GitHub Pages can replay them without a server.
// Usage: start the app (run.bat), then "npm run build:demo".
import { mkdir, rm, writeFile } from 'node:fs/promises';

const API = process.env.XRAY_API || 'http://127.0.0.1:8080/api';
const OUT = new URL('../../docs/', import.meta.url);

async function call(path, body) {
  const response = await fetch(API + path, body
    ? { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }
    : undefined);
  if (!response.ok) throw new Error(path + ' answered ' + response.status);
  return response.json();
}

await rm(new URL('assets/', OUT), { recursive: true, force: true });
await rm(new URL('demo/', OUT), { recursive: true, force: true });
await mkdir(new URL('demo/', OUT), { recursive: true });

const [samples, info] = await Promise.all([call('/samples'), call('/info')]);
await writeFile(new URL('demo/samples.json', OUT), JSON.stringify(samples));
await writeFile(new URL('demo/info.json', OUT), JSON.stringify({ ...info, database: 'none (recorded demo)' }));
let bytes = 0;
for (const sample of samples) {
  const trace = await call('/trace', { title: sample.title, source: sample.source, stdin: '' });
  const complexity = await call('/complexity', { source: sample.source });
  if (trace.status !== 'OK' || complexity.status !== 'OK') throw new Error(sample.id + ' did not record cleanly');
  const text = JSON.stringify({ trace, complexity });
  bytes += text.length;
  await writeFile(new URL('demo/' + sample.id + '.json', OUT), text);
  console.log(sample.id.padEnd(18), trace.steps.length + ' steps', complexity.summary.time?.label);
}
await writeFile(new URL('.nojekyll', OUT), '');
console.log('Recorded ' + samples.length + ' samples, ' + Math.round(bytes / 1024) + ' kB');
