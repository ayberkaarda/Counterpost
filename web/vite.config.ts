import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

const server = process.env['COUNTERPOST_URL'] ?? 'http://localhost:8080';

export default defineConfig({
  plugins: [react()],
  server: { port: 5173, strictPort: true, proxy: { '/v1': server } },
  test: {
    environment: 'jsdom',
    include: ['src/**/*.test.{ts,tsx}'],
    setupFiles: ['src/test/setup.ts'],
    restoreMocks: true,
  },
});
