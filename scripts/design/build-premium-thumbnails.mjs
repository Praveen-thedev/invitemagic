import {mkdirSync,readFileSync,writeFileSync} from 'node:fs';
import {spawnSync} from 'node:child_process';
import {join} from 'node:path';
import {fileURLToPath} from 'node:url';

const root=fileURLToPath(new URL('../../src/main/resources/',import.meta.url));
const samples=process.argv[2];
if(!samples) throw new Error('Provide the PremiumCollectionTests sample directory');
const families=JSON.parse(readFileSync(join(root,'templates/premium-families.json'),'utf8'));
const output=join(root,'templates/thumbnails');
mkdirSync(output,{recursive:true});
for(const family of families) for(const language of ['en','hi']) {
  const result=spawnSync('ffmpeg',['-v','error','-nostdin','-threads','1',
    '-i',join(samples,family.art,language,'invitation-1.png'),
    '-vf','scale=272:340:flags=lanczos','-frames:v','1','-threads','1','-c:v','png','-f','image2pipe','pipe:1'],
    {maxBuffer:512*1024});
  if(result.status!==0) throw result.error??new Error(String(result.stderr));
  if(result.stdout.length===0||result.stdout.length>128*1024) throw new Error('Thumbnail exceeds the delivery budget');
  writeFileSync(join(output,`${family.art}-${language}.png`),result.stdout);
}
