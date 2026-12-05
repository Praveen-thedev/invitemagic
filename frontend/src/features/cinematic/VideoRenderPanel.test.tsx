import {QueryClientProvider} from '@tanstack/react-query';
import {render,screen,waitFor} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {afterEach,beforeEach,expect,it,vi} from 'vitest';
import {session} from '../../api/client';
import {makeQueryClient} from '../../app/App';
import {setAppLanguage} from '../../i18n/locale';
import type {Storyboard,StoryboardOptions,VideoJob} from '../../types/api';
import {VideoRenderPanel} from './VideoRenderPanel';

const body:StoryboardOptions={templateCode:'ROYAL_PALACE_01',templateVersion:1,locale:'hi',includeHashtag:false};
const story:Storyboard={templateCode:body.templateCode,templateVersion:1,locale:'hi',snapshotFingerprint:'a'.repeat(64),
  canvas:{width:576,height:1024},totalDurationMs:20000,scenes:[],warnings:[]};
const fixture:VideoJob={id:'49a45f11-5732-409b-a96b-b0808930b66b',status:'QUEUED',phase:'WAITING',progress:0,
  attempts:0,cancelRequested:false,failureCode:null,failureScene:null,retryable:false,
  createdAt:new Date().toISOString(),updatedAt:new Date().toISOString(),startedAt:null,finishedAt:null,video:null};
const ok=(value:unknown,status=200)=>new Response(JSON.stringify(value),{status,headers:{'Content-Type':'application/json'}});
beforeEach(()=>session.set('fixture-bearer'));
afterEach(()=>{session.set(null);setAppLanguage('en');vi.unstubAllGlobals();});

function open(draft=true) {
  return render(<QueryClientProvider client={makeQueryClient()}><VideoRenderPanel id="12"
    draft={draft?{story,options:body}:null} reloadStoryboard={()=>{}}/></QueryClientProvider>);
}

it('reuses one key across a failed submit, loads status and cancels the job',async()=>{
  let job:VideoJob|null=null;
  let failed=false;
  const user=userEvent.setup();
  const fetcher=vi.fn((path:string,options:RequestInit)=>{
    if(path.endsWith('/music')) return Promise.resolve(ok([{code:'PALACE_DUSK_V1',name:'Palace Dusk',license:'CC0-1.0'}]));
    if(path.endsWith('/cancel')) {
      job={...fixture,status:'CANCELLED',phase:'DONE'};
      return Promise.resolve(ok(job));
    }
    if(options.method==='POST') {
      if(!failed) {failed=true;return Promise.resolve(ok({detail:'Connection interrupted'},503));}
      job=fixture;
      return Promise.resolve(ok(job,202));
    }
    return Promise.resolve(ok({rendererAvailable:true,jobs:job?[job]:[],hasMore:false}));
  });
  vi.stubGlobal('fetch',fetcher);
  open();
  const renderVideo=await screen.findByRole('button',{name:'Render video'});
  await screen.findByRole('option',{name:'Palace Dusk · CC0-1.0'});
  await user.selectOptions(screen.getByLabelText('Background music'),'PALACE_DUSK_V1');
  await user.click(renderVideo);
  expect(await screen.findByRole('alert')).toHaveTextContent('Connection interrupted');
  await user.click(renderVideo);
  expect(await screen.findByRole('progressbar')).toHaveAttribute('value','0');
  const requests=fetcher.mock.calls.filter(([path,options])=>path.endsWith('/videos')&&options.method==='POST');
  expect(requests).toHaveLength(2);
  const keys=requests.map(([,options])=>(options.headers as Headers).get('Idempotency-Key'));
  expect(keys[0]).toBeTruthy();
  expect(keys[0]).toEqual(keys[1]);
  expect(JSON.parse(String(requests[0][1].body))).toMatchObject({musicCode:'PALACE_DUSK_V1',options:{locale:'hi'}});
  await user.click(screen.getByRole('button',{name:'Cancel video'}));
  expect(await screen.findByText('Cancelled',{exact:true})).toBeVisible();
});

it('loads a bounded private result without a storyboard draft and revokes the playback URL',async()=>{
  setAppLanguage('hi');
  const user=userEvent.setup();
  const create=vi.fn(()=>'blob:fixture-video');
  const revoke=vi.fn();
  vi.stubGlobal('URL',class extends URL {static createObjectURL=create;static revokeObjectURL=revoke;});
  const completed:VideoJob={...fixture,status:'COMPLETED',phase:'DONE',progress:100,video:{
    byteCount:4,durationMs:20000,frameCount:600,width:1080,height:1920,fps:30,videoCodec:'h264',audioCodec:null,sha256:'b'.repeat(64),
  }};
  const fetcher=vi.fn((path:string,options:RequestInit)=>{
    expect((options.headers as Headers).has('Authorization')).toBe(true);
    if(path.endsWith('/content')) return Promise.resolve(new Response('mp4!',{
      headers:{'Content-Type':'video/mp4','Content-Length':'4'},
    }));
    return Promise.resolve(ok({rendererAvailable:true,jobs:[completed],hasMore:false}));
  });
  vi.stubGlobal('fetch',fetcher);
  const {unmount,container}=open(false);
  await user.click(await screen.findByRole('button',{name:'चलाने के लिए वीडियो लोड करें'}));
  await waitFor(()=>expect(container.querySelector('video')).toHaveAttribute('src','blob:fixture-video'));
  const calls=fetcher.mock.calls.filter(([path])=>path.endsWith('/content'));
  expect((calls[0][1].headers as Headers).get('Authorization')).toBe('Bearer fixture-bearer');
  expect(calls[0][1].cache).toBe('no-store');
  unmount();
  expect(revoke).toHaveBeenCalledWith('blob:fixture-video');
});

it('aborts an in-flight history read when the studio is left',async()=>{
  let signal:AbortSignal|null|undefined;
  vi.stubGlobal('fetch',vi.fn((_path:string,options:RequestInit)=>{
    signal=options.signal;
    return new Promise<Response>(()=>{});
  }));
  const {unmount}=open(false);
  await waitFor(()=>expect(signal).toBeDefined());
  expect(signal?.aborted).toBe(false);
  unmount();
  expect(signal?.aborted).toBe(true);
});
