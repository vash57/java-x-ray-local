import React, { useState } from 'react';
import { isCorrect } from './quiz.js';

/** One prediction question. onResult is told whether the answer was right; onContinue moves to the next step. */
export default function Quiz({ question, onResult, onContinue }) {
  const [given, setGiven] = useState('');
  const [verdict, setVerdict] = useState(null); // null, true or false

  const check = (value = given) => {
    if (verdict !== null || value === '') return;
    const right = isCorrect(question, value);
    setGiven(value);
    setVerdict(right);
    onResult(right);
  };
  const shownAnswer = question.kind === 'choice' ? question.options.find((o) => o.value === question.answer).label : question.answer;

  return (
    <form
      className={'quiz' + (verdict === true ? ' right' : verdict === false ? ' wrong' : '')}
      onSubmit={(e) => {
        e.preventDefault();
        if (verdict === null) check();
        else onContinue();
      }}
    >
      <span className="badge">Quiz</span>
      <p>{question.prompt}</p>
      {question.kind === 'choice' ? (
        <div className="choices">
          {question.options.map((o) => (
            <button type="button" key={o.value} disabled={verdict !== null} className={given === o.value ? 'chosen' : ''} onClick={() => check(o.value)}>
              {o.label}
            </button>
          ))}
        </div>
      ) : (
        <input autoFocus value={given} onChange={(e) => setGiven(e.target.value)} disabled={verdict !== null} placeholder="Type your prediction" aria-label="Your answer" />
      )}
      {verdict !== null && (
        <div className="verdict" role="status">
          {verdict ? 'Correct.' : 'Not quite.'} The answer is <code>{shownAnswer}</code>.
        </div>
      )}
      <div className="quiz-actions">
        {verdict === null ? (
          <>
            {question.kind === 'text' && <button type="submit" className="primary" disabled={given === ''}>Check</button>}
            <button type="button" onClick={onContinue}>Skip</button>
          </>
        ) : (
          <button type="submit" className="primary" autoFocus>Continue ▶</button>
        )}
      </div>
    </form>
  );
}
