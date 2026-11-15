import {copyFile,mkdir,access} from 'node:fs/promises';
import {fileURLToPath} from 'node:url';
const root=fileURLToPath(new URL('../../',import.meta.url));
for(const name of ['index.html','app.js','app.css']){
  const target=`${root}src/main/resources/static/${name}`,backup=`${root}frontend/legacy/${name}`;
  await mkdir(`${root}frontend/legacy`,{recursive:true});
  try{await access(backup);}catch{await copyFile(target,backup);}
  await copyFile(`${root}frontend/dist/${name}`,target);
}
process.stdout.write('Published static entry files; original prototype preserved in frontend/legacy.\n');
