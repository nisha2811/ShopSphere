import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';
import { fileURLToPath } from 'node:url';

export default defineConfig(({ mode }) => {
  const envDir = fileURLToPath(new URL('..', import.meta.url));
  const env = loadEnv(mode, envDir, 'VITE_');
  const backendUrl = env.VITE_BACKEND_URL || 'http://localhost:8088';

  return {
    plugins: [react()],
    envDir,
    server: {
      port: 5173,
      proxy: {
        '/api': {
          target: backendUrl,
          changeOrigin: true,
          secure: false
        },
        '/swagger-ui.html': {
          target: backendUrl,
          changeOrigin: true,
          secure: false
        },
        '/swagger-ui': {
          target: backendUrl,
          changeOrigin: true,
          secure: false
        },
        '/v3/api-docs': {
          target: backendUrl,
          changeOrigin: true,
          secure: false
        }
      }
    }
  };
});
