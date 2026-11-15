import {spawnSync} from 'node:child_process';
const env={...process.env,VITE_API_BASE_URL:''};
for(const args of [['node_modules/typescript/bin/tsc','-b'],['node_modules/vite/bin/vite.js','build']]) {
  const result=spawnSync(process.execPath,args,{stdio:'inherit',env});
  if(result.status!==0)process.exit(result.status||1);
}
await import('./publish-backend.mjs');
