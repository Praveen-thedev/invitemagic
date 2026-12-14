import {randomInt,randomUUID} from 'node:crypto';
import {readFile} from 'node:fs/promises';
import {request as httpRequest} from 'node:http';
import {crc32,deflateSync} from 'node:zlib';
import {expect,test} from '@playwright/test';

const direct=process.env.E2E_INGRESS_DIRECT;
const inner=process.env.E2E_INGRESS_INNER;
const outer=process.env.E2E_INGRESS_OUTER;
test.skip(!direct||!inner||!outer,'Requires the disposable ingress and test-only loopback addresses');

function status(origin:string,address:string,headers:Record<string,string>={}) {
  const host=new URL(origin);
  if(host.protocol!=='http:'||host.hostname!=='127.0.0.1'||Number(host.port)<1024) throw new Error('Loopback fixture required');
  return new Promise<number>((resolve,reject)=>{
    const req=httpRequest(new URL('/api/v1/auth/login',host),{method:'POST',localAddress:address,timeout:5000,
      headers:{'Content-Type':'application/json','Content-Length':'2',...headers}},res=>{
      res.resume();
      res.on('end',()=>resolve(res.statusCode??0));
    });
    req.on('error',reject);
    req.on('timeout',()=>req.destroy(new Error('Fixture timed out')));
    req.end('{}');
  });
}

test('edge replaces forged proxy values and preserves independent client budgets through two hops',async()=>{
  test.setTimeout(45000);
  const forge=(i:number)=>({'X-InviteMagic-Client-IP':'192.0.2.'+i,'X-Forwarded-For':'192.0.2.'+i,
    'X-Real-IP':'192.0.2.'+i,Forwarded:'for=192.0.2.'+i});
  for(let i=1;i<=21;i++) expect(await status(inner!,'127.0.0.2',forge(i))).toBe(i===21?429:400);
  expect(await status(inner!,'127.0.0.3',forge(22))).toBe(400);
  for(let i=1;i<=21;i++) expect(await status(outer!,'127.0.0.5',forge(i))).toBe(i===21?429:400);
  expect(await status(outer!,'127.0.0.6',forge(22))).toBe(400);
  for(let i=1;i<=21;i++) expect(await status(direct!,'127.0.0.7',forge(i))).toBe(i===21?429:400);
});

test('edge bounds simultaneously buffered photo upload requests',async()=>{
  const host=new URL(inner!);
  if(host.protocol!=='http:'||host.hostname!=='127.0.0.1'||Number(host.port)<1024) throw new Error('Loopback fixture required');
  const waiting:ReturnType<typeof httpRequest>[]=[];
  const reserve=(localAddress:string)=>new Promise<number>((resolve,reject)=>{
    const req=httpRequest(new URL('/api/v1/studio/drafts/00000000-0000-4000-8000-000000000001/photos',host),{
      method:'POST',localAddress,timeout:6000,headers:{Expect:'100-continue','Content-Length':'4194304',
        'Content-Type':'application/octet-stream'},
    },res=>{res.resume();resolve(res.statusCode??0);});
    waiting.push(req);
    req.on('continue',()=>resolve(100));
    req.on('error',reject);
    req.on('timeout',()=>req.destroy(new Error('Buffered upload fixture timed out')));
    req.flushHeaders();
  });
  try {
    const first='127.0.0.8';
    expect(await Promise.all(Array.from({length:4},()=>reserve(first)))).toEqual(Array(4).fill(100));
    expect(await reserve(first)).toBe(429);
    const others=Array.from({length:12},(_,i)=>'127.0.0.'+(9+Math.floor(i/4)));
    expect(await Promise.all(others.map(reserve))).toEqual(Array(12).fill(100));
    expect(await reserve('127.0.0.12')).toBe(429);
  } finally {
    for(const request of waiting)request.destroy();
  }
});

test('rejected credentials stay out of HTTP responses and application logs',async({request})=>{
  const log=process.env.E2E_INGRESS_BACKEND_LOG;
  test.skip(!log,'Requires the private synthetic backend fixture log');
  const value='synthetic-rejected-'+randomUUID()+'X'.repeat(65);
  const response=await request.post(new URL('/api/v1/auth/login',inner!).toString(),{
    data:{login:'log-policy@example.test',password:value},
  });
  expect(response.status()).toBe(400);
  expect((await response.text()).includes(value)).toBe(false);
  expect((await readFile(log!,'utf8')).includes(value)).toBe(false);
});

function pngChunk(type:string,data:Buffer) {
  const chunk=Buffer.alloc(12+data.length);
  chunk.writeUInt32BE(data.length);
  chunk.write(type,4,4,'ascii');
  data.copy(chunk,8);
  chunk.writeUInt32BE(crc32(chunk.subarray(4,-4)),chunk.length-4);
  return chunk;
}

function photo(bytes:number) {
  const signature=Buffer.from([137,80,78,71,13,10,26,10]);
  const header=Buffer.alloc(13);
  header.writeUInt32BE(64,0);header.writeUInt32BE(64,4);header[8]=8;header[9]=2;
  const begin=Buffer.concat([signature,pngChunk('IHDR',header),pngChunk('IDAT',deflateSync(Buffer.alloc(64*(1+64*3))))]);
  const end=pngChunk('IEND',Buffer.alloc(0));
  const padding=pngChunk('npAd',Buffer.alloc(bytes-begin.length-end.length-12));
  return Buffer.concat([begin,padding,end]);
}

test('only the authorized Studio photo POST receives the 10 MiB upload contract',async({request})=>{
  test.setTimeout(90000);
  const mebibyte=1048576;
  const source=new URL(inner!);
  expect(source.hostname).toBe('127.0.0.1');
  const root=inner!+'/api/v1';
  const actor=async()=>{
    const login=randomUUID()+'@example.test',password=randomUUID()+'Aa9!';
    expect((await request.post(root+'/auth/register',{data:{login,password,displayName:'Ingress fixture',
      phoneNumber:'65'+randomInt(1000000000,9999999999)}})).status()).toBe(201);
    const signed=await request.post(root+'/auth/login',{data:{login,password}});
    expect(signed.status()).toBe(200);
    return {Authorization:'Bearer '+(await signed.json()).accessToken};
  };
  const headers=await actor(), stranger=await actor();
  const drafts=root+'/studio/drafts';
  const created=await request.post(drafts,{headers});
  expect(created.status()).toBe(201);
  const draft=await created.json(), path=drafts+'/'+draft.id;
  const saved=await request.put(path,{headers,data:{revision:0,step:'personalize',
    payload:{...draft.payload,cardTemplate:'FLORAL_ROMANCE_CARD'}}});
  expect(saved.status()).toBe(200);
  const upload=(data:Buffer,authorization:Record<string,string>={})=>request.post(path+'/photos',{
    headers:{...authorization,'Content-Type':'application/octet-stream','X-Photo-Consent':'true','Idempotency-Key':randomUUID()},data,
  });
  const aboveGeneral=photo(3*mebibyte+1);
  expect((await upload(aboveGeneral)).status()).toBe(401);
  expect((await upload(aboveGeneral,stranger)).status()).toBe(404);
  expect((await upload(Buffer.alloc(3*mebibyte+1),headers)).status()).toBe(400);
  for (const size of [3*mebibyte-1,3*mebibyte,3*mebibyte+1,10*mebibyte-1,10*mebibyte]) {
    const result=await upload(photo(size),headers);
    expect(result.status()).toBe(201);
    const file=await result.json();
    expect(file.width).toBe(64);
    const privatePath=path+'/photos/'+file.id;
    expect((await request.get(privatePath,{headers:stranger})).status()).toBe(404);
    expect((await request.get(privatePath,{headers})).headers()['content-type']).toBe('image/jpeg');
    if (size===3*mebibyte-1) expect((await request.delete(privatePath,{headers})).status()).toBe(204);
  }
  expect((await upload(photo(10*mebibyte+1),headers)).status()).toBe(413);
  const responses=await Promise.all([upload(aboveGeneral,headers),upload(aboveGeneral,headers)]);
  expect(responses.map(response=>response.status())).toEqual([201,201]);
  const unrelated=await request.post(root+'/auth/login',{headers:{'Content-Type':'application/json'},data:aboveGeneral});
  expect(unrelated.status()).toBe(413);
  const atGeneral=await request.post(root+'/auth/login',{headers:{'Content-Type':'application/json'},data:Buffer.alloc(3*mebibyte)});
  expect(atGeneral.status()).toBe(400);
  const invalidPath=await request.post(drafts+'/not-a-uuid/photos',{headers,data:aboveGeneral});
  expect(invalidPath.status()).toBe(413);
  expect((await request.get(path+'/photos',{headers})).status()).toBe(200);
  const wrongMethod=await request.fetch(path+'/photos',{method:'GET',headers,data:aboveGeneral});
  expect(wrongMethod.status()).toBe(413);
});
