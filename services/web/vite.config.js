import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// `npm run dev` proxies the API to a running gateway (compose: 8080, kind: 30180).
export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      '/v1': process.env.GATEWAY_URL || 'http://localhost:8080',
      '/graphql': process.env.GATEWAY_URL || 'http://localhost:8080',
    },
  },
});
