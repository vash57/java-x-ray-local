// Theme choice: 'auto' follows the operating system, 'light' and 'dark' override it.
const KEY = 'xray-theme';
const system = () => (window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light');

export function storedTheme() {
  try {
    const saved = localStorage.getItem(KEY);
    return saved === 'light' || saved === 'dark' ? saved : 'auto';
  } catch {
    return 'auto';
  }
}

export function applyTheme(choice) {
  document.documentElement.dataset.theme = choice === 'auto' ? system() : choice;
  try {
    if (choice === 'auto') localStorage.removeItem(KEY);
    else localStorage.setItem(KEY, choice);
  } catch {
    // private browsing: the choice just lasts for this visit
  }
}

/** Calls back when the operating system switches between light and dark. */
export function watchSystem(callback) {
  const query = window.matchMedia('(prefers-color-scheme: dark)');
  query.addEventListener('change', callback);
  return () => query.removeEventListener('change', callback);
}
