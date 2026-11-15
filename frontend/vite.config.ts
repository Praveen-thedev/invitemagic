import { loadEnv, createLogger } from 'vite';
import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';
const redact = (value: string) => value.replace(/(\/api\/v1\/public\/(?:invitations|shares|guests)\/)[^\s/?"']+/g, '$1[redacted]').replace(/(\/(?:i|g)\/)[^\s/?"']+/g, '$1[redacted]');
export default defineConfig(({mode}) => {
  const env = loadEnv(mode, process.cwd(), 'VITE_');
  const logger = createLogger();
  const error = logger.error.bind(logger), warn = logger.warn.bind(logger);
  logger.error = (message, options) => error(redact(message), options);
  logger.warn = (message, options) => warn(redact(message), options);
  const target=env.VITE_API_BASE_URL || 'http://localhost:8080';
  return {plugins:[react()],customLogger:logger, server:{port:5173,strictPort:true,proxy:{'/api':{target,changeOrigin:true,configure(proxy){proxy.on('proxyReq',(outgoing,incoming)=>{if(incoming.headers.origin&&['http://127.0.0.1:5173','http://localhost:5173','http://127.0.0.1:4173','http://localhost:4173'].includes(incoming.headers.origin))outgoing.setHeader('Origin',new URL(target).origin);});}}}},
    preview:{port:4173,headers:{'Referrer-Policy':'no-referrer'}}, build:{sourcemap:false,rollupOptions:{output:{entryFileNames:'app.js',assetFileNames:asset=>asset.names?.some(name=>name.endsWith('.css'))?'app.css':'assets/[name]-[hash][extname]'}}},
    test:{environment:'jsdom',setupFiles:['./src/test/setup.ts'],include:['src/**/*.test.{ts,tsx}'],restoreMocks:true}};
});
