import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

export default defineConfig({
  plugins: [react()],
  server: {
    // the login only sends people back to this address
    port: 5173,
    strictPort: true,
    // one address for the browser, so nothing needs cors
    proxy: {
      '/v1': process.env.GATEWAY ?? 'http://localhost:8095',
      '/files': {
        target: 'http://localhost:8097',
        // the host is part of the signature
        changeOrigin: true,
        rewrite: path => path.replace(/^\/files/, ''),
      },
    },
  },
});
