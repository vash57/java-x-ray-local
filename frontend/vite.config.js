import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// "npm run dev" serves the page on 5173 and passes /api calls on to Spring Boot.
// "npm run build" puts the finished page inside the backend, so one jar serves everything.
// "npm run build:demo" builds the server-less demo into docs/, which GitHub Pages serves.
export default defineConfig(({ mode }) => ({
  plugins: [react()],
  base: mode === 'demo' ? './' : '/',
  server: {
    host: '127.0.0.1',
    port: 5173,
    proxy: { '/api': 'http://127.0.0.1:8080' },
  },
  build: mode === 'demo'
    ? { outDir: '../docs', emptyOutDir: false }
    : { outDir: '../backend/src/main/resources/static', emptyOutDir: true },
}));
