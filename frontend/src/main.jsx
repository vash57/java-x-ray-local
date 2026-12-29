import React from 'react';
import { createRoot } from 'react-dom/client';
import App from './App.jsx';
import { applyTheme, storedTheme } from './theme.js';
import './styles.css';

applyTheme(storedTheme()); // before the first paint, so the page does not flash in the wrong theme
createRoot(document.getElementById('root')).render(<App />);
