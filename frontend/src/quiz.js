// Quiz mode: before a step is shown, ask the learner to predict what it will show.
// Every question is made from the recorded trace, so the answer is what really happened.

const SIMPLE = ['string', 'boxed'];
const top = (step) => step.frames[step.frames.length - 1];

/** A value the learner can type: a primitive, null, a String or a boxed number. */
function typable(value, heap) {
  if (value.ref == null) return true;
  const object = heap.find((o) => o.id === value.ref);
  return !!object && SIMPLE.includes(object.kind);
}
const differs = (a, b) => !a || a.text !== b.text || a.ref !== b.ref;

/** Returns the question to ask before moving from step i to step i + 1, or null if there is nothing to ask. */
export function makeQuestion(trace, i, source) {
  const now = trace.steps[i];
  const next = trace.steps[i + 1];
  if (!next || now.frames.length === 0 || now.type === 'RETURN' || now.type === 'EXCEPTION') return null;
  if (next.type === 'CALL' || next.type === 'EXCEPTION' || next.type === 'END') return null;
  if (next.frames.length !== now.frames.length || top(next).method !== top(now).method) return null;
  const line = now.line;
  const text = (prompt, answer) => ({ kind: 'text', prompt, answer });

  // 1. the value a method is about to return
  if (next.type === 'RETURN') {
    return next.result && typable(next.result, next.heap) ? text(`Line ${line} is a return. What value does ${top(now).method} return?`, next.result.text) : null;
  }
  // 2. a local variable that is created or changed
  for (const v of top(next).vars) {
    const old = top(now).vars.find((o) => o.name === v.name);
    if (differs(old && old.value, v.value) && typable(v.value, next.heap)) {
      return text(`After line ${line} runs, what is the value of ${v.name}?`, v.value.text);
    }
  }
  // 3. a field or an array element that is changed
  for (const object of next.heap) {
    const before = now.heap.find((o) => o.id === object.id);
    if (!before || !['object', 'array', 'list'].includes(object.kind)) continue;
    for (const f of object.fields) {
      const old = before.fields.find((o) => o.name === f.name);
      if (old && differs(old.value, f.value) && typable(f.value, next.heap)) {
        const what = object.kind === 'object' ? `field ${f.name} of the ${object.type} object #${object.id}` : `element [${f.name}] of the ${object.type} #${object.id}`;
        return text(`After line ${line} runs, what is ${what}?`, f.value.text);
      }
    }
  }
  for (const v of next.statics) {
    const old = now.statics.find((o) => o.name === v.name);
    if (old && differs(old.value, v.value) && typable(v.value, next.heap)) {
      return text(`After line ${line} runs, what is the static field ${v.name}?`, v.value.text);
    }
  }
  // 4. text printed on the console
  const printed = trace.stdout.slice(now.outLen, next.outLen).replace(/\r/g, '').replace(/\n$/, '');
  if (printed.trim() && printed.length <= 80 && !printed.includes('\n')) {
    return { kind: 'text', prompt: `What does line ${line} print?`, answer: printed, printed: true };
  }
  // 5. which way a condition goes
  const lines = source.split('\n');
  if (next.type === 'LINE' && /\b(if|while|for)\b/.test(lines[line - 1] || '')) {
    const method = trace.classes.filter((c) => c.name === now.className).flatMap((c) => c.methods).find((m) => m.name === now.method && m.descriptor === now.descriptor);
    const options = new Set([next.line]);
    (method ? method.instructions : []).forEach((ins, n, all) => {
      const jump = ins.line === line && ins.text.match(/^if\w* (\d+)$/);
      if (!jump) return;
      const target = all.find((x) => x.offset === Number(jump[1]));
      [target, all[n + 1]].forEach((x) => x && x.line > 0 && x.line !== line && options.add(x.line));
    });
    if (options.size >= 2) {
      return {
        kind: 'choice',
        prompt: `Line ${line} tests a condition. Which line runs next?`,
        answer: String(next.line),
        options: [...options].sort((a, b) => a - b).map((n) => ({ value: String(n), label: `Line ${n}: ${(lines[n - 1] || '').trim()}` })),
      };
    }
  }
  return null;
}

const unquote = (s) => s.trim().replace(/^(["'])(.*)\1$/s, '$2');

/** Forgiving comparison: quotes are optional, and 5 equals 5.0. */
export function isCorrect(question, given) {
  if (question.kind === 'choice') return given === question.answer;
  if (question.printed) return given.trim() === question.answer.trim();
  const expected = unquote(question.answer.replace(/\\"/g, '"').replace(/\\n/g, '\n').replace(/\\\\/g, '\\'));
  const answer = unquote(given);
  const quoted = /^["']/.test(question.answer);
  if (!quoted && answer !== '' && expected !== '' && !Number.isNaN(Number(expected)) && !Number.isNaN(Number(answer))) {
    return Number(expected) === Number(answer);
  }
  return quoted ? answer === expected : answer.toLowerCase() === expected.toLowerCase();
}
