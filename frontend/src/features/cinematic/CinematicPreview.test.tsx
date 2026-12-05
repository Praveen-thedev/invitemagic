import {QueryClientProvider} from '@tanstack/react-query';
import {render,screen,waitFor,within} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {afterEach,beforeEach,expect,it,vi} from 'vitest';
import {session} from '../../api/client';
import {makeQueryClient} from '../../app/App';
import {setAppLanguage} from '../../i18n/locale';
import type {Storyboard,StoryboardOptions} from '../../types/api';
import {CinematicPreview} from './CinematicPreview';

const template={templateCode:'ROYAL_PALACE_01',templateVersion:1,displayNames:{en:'Royal Palace',hi:'शाही महल'},
  canvas:{width:576,height:1024},locales:['en','hi'],ceremonySelection:true,hashtag:true,customClosing:true};
const schedule={scheduleVersion:2,primary:{date:'2099-01-09',venue:'Palace',city:null},
  ceremonies:[{id:5,title:'Garden Haldi'},{id:10,title:'Evening Sangeet'}]};
const json=(body:unknown,status=200)=>new Response(JSON.stringify(body),{status,headers:{'Content-Type':'application/json'}});
const image=()=>new Response('PNG',{headers:{'Content-Type':'image/png'}});
const settings=(locale:'en'|'hi'='en'):Storyboard=>({
  templateCode:'ROYAL_PALACE_01',templateVersion:1,locale,snapshotFingerprint:'a'.repeat(64),
  canvas:{width:576,height:1024},totalDurationMs:20500,warnings:[],
  scenes:['Opening','Couple','Haldi','Sangeet','Closing'].map((title,index)=>({
    sceneKey:title.toLowerCase(),kind:'OPENING',title,startMs:index*4200,durationMs:4500,
    transitionOut:{type:'CUT',durationMs:0},motion:'NONE',
  })),
});
let serial=0;
const create=vi.fn(()=>`blob:cinematic/${++serial}`);
const revoke=vi.fn();
const auth='fixture-token';

beforeEach(()=>{
  serial=0;
  create.mockClear();
  revoke.mockClear();
  session.set(auth);
  vi.stubGlobal('URL',class extends URL {
    static createObjectURL=create;
    static revokeObjectURL=revoke;
  });
});
afterEach(()=>{session.set(null);setAppLanguage('en');vi.unstubAllGlobals();});

function open() {
  return render(<QueryClientProvider client={makeQueryClient()}><CinematicPreview id="42" eventId={3}/></QueryClientProvider>);
}

function mockBackend(preview:(path:string,call:RequestInit)=>Response|Promise<Response>,
    story:(options:StoryboardOptions)=>Storyboard=settingsForOptions) {
  const fetcher=vi.fn((path:string,call:RequestInit)=>{
    if (path.endsWith('/templates')) return Promise.resolve(json([template]));
    if (path.includes('/cinematic/videos')) return Promise.resolve(json({rendererAvailable:false,jobs:[],hasMore:false}));
    if (path.endsWith('/cinematic/music')) return Promise.resolve(json([]));
    if (path.endsWith('/ceremonies')) return Promise.resolve(json(schedule));
    if (path.endsWith('/storyboard')) return Promise.resolve(json(story(JSON.parse(String(call.body)) as StoryboardOptions)));
    return Promise.resolve(preview(path,call));
  });
  vi.stubGlobal('fetch',fetcher);
  return fetcher;
}
const settingsForOptions=(options:StoryboardOptions)=>settings(options.locale);
const writes=(calls:[string,RequestInit][],suffix:string)=>calls.filter(([path])=>path.endsWith(suffix));

it('sends the exact draft and fetches only the visible thumbnails with a bearer header',async()=>{
  const user=userEvent.setup();
  const fetcher=mockBackend(()=>image());
  const component=open();
  await screen.findByText('Royal Palace · v1');
  expect(writes(fetcher.mock.calls,'/preview')).toHaveLength(0);
  await user.click(screen.getByRole('checkbox',{name:'Evening Sangeet'}));
  await user.selectOptions(screen.getByLabelText('Scene language'),'hi');
  await user.click(screen.getByRole('checkbox',{name:'Show a hashtag in the closing scene'}));
  await user.selectOptions(screen.getByLabelText('Saved hashtag language'),'hi-Latn');
  await user.type(screen.getByLabelText('Hashtag override (optional)'),'#Garden');
  await user.type(screen.getByLabelText('Closing message (optional)'),'Join us');
  await user.click(screen.getByRole('button',{name:'Generate storyboard'}));
  expect(await screen.findByRole('img',{name:'Scene preview for Opening'})).toHaveAttribute('src','blob:cinematic/1');
  const [story]=writes(fetcher.mock.calls,'/storyboard');
  expect(JSON.parse(String(story[1].body))).toEqual({
    templateCode:'ROYAL_PALACE_01',templateVersion:1,locale:'hi',ceremonyIds:[5],includeHashtag:true,
    messageLanguage:'hi-Latn',hashtagOverride:'#Garden',closingText:'Join us',
  });
  await waitFor(()=>expect(writes(fetcher.mock.calls,'/preview')).toHaveLength(4));
  const frame=writes(fetcher.mock.calls,'/preview')[0];
  expect(frame[0]).toBe('/api/v1/invitations/42/cinematic/scenes/opening/preview');
  expect((frame[1].headers as Headers).get('Authorization')).toBe('Bearer '+auth);
  expect(frame[1].cache).toBe('no-store');
  expect(JSON.parse(String(frame[1].body)).snapshotFingerprint).toBe('a'.repeat(64));
  const thumbnails=screen.getByRole('list',{name:'Storyboard scenes'});
  expect(within(thumbnails).getByRole('button',{name:'Preview Opening'})).toHaveAttribute('aria-pressed','true');
  await user.click(screen.getByRole('button',{name:'Next scenes'}));
  expect(await screen.findByRole('img',{name:'Scene preview for Closing'})).toBeVisible();
  expect(revoke).toHaveBeenCalledTimes(4);
  component.unmount();
  expect(revoke).toHaveBeenCalledTimes(5);
});

it('keeps the options when a stale frame requires a fresh storyboard',async()=>{
  const user=userEvent.setup();
  let stale=true;
  const fetcher=mockBackend(()=>stale?json({detail:'stale'},409):image());
  open();
  await user.type(await screen.findByLabelText('Closing message (optional)'),'Keep my draft');
  await user.click(screen.getByRole('button',{name:'Generate storyboard'}));
  expect(await screen.findByRole('alert')).toHaveTextContent('Your options are still here.');
  expect(screen.getByLabelText('Closing message (optional)')).toHaveValue('Keep my draft');
  stale=false;
  await user.click(screen.getByRole('button',{name:'Reload storyboard'}));
  expect(await screen.findByRole('img',{name:'Scene preview for Opening'})).toBeVisible();
  const bodies=writes(fetcher.mock.calls,'/storyboard').map(([,call])=>call.body);
  expect(bodies).toHaveLength(2);
  expect(bodies[0]).toEqual(bodies[1]);
});

it('offers a localized retry and validates Unicode length',async()=>{
  setAppLanguage('hi');
  const user=userEvent.setup();
  let first=true;
  const fetcher=mockBackend(path=>{
    if (first && path.includes('/opening/')) {
      first=false;
      return json({detail:'पूर्वावलोकन उपलब्ध नहीं है'},503);
    }
    return image();
  },options=>({...settings(options.locale),warnings:['UNSUPPORTED_GLYPHS']}));
  open();
  expect(await screen.findByText('शाही महल · v1')).toBeVisible();
  const closing=screen.getByLabelText('समापन संदेश (वैकल्पिक)');
  await user.click(closing);
  await user.paste('💌'.repeat(151));
  await user.click(screen.getByRole('button',{name:'स्टोरीबोर्ड बनाएँ'}));
  expect(await screen.findByRole('alert')).toHaveTextContent('अधिकतम 150 वर्ण');
  expect(writes(fetcher.mock.calls,'/storyboard')).toHaveLength(0);
  await user.clear(closing);
  await user.click(screen.getByRole('button',{name:'स्टोरीबोर्ड बनाएँ'}));
  expect(await screen.findByRole('alert')).toHaveTextContent('पूर्वावलोकन उपलब्ध नहीं है');
  expect(screen.getByText(/इमोजी/)).toBeVisible();
  await user.click(screen.getByRole('button',{name:'पूर्वावलोकन फिर लोड करें'}));
  expect(await screen.findByRole('img',{name:'Opening का दृश्य पूर्वावलोकन'})).toBeVisible();
});

it('aborts the obsolete preview when draft options change',async()=>{
  let signal:AbortSignal|null|undefined;
  const user=userEvent.setup();
  mockBackend((_path,call)=>{
    signal=call.signal;
    return new Promise(()=>{});
  });
  open();
  await user.click(await screen.findByRole('button',{name:'Generate storyboard'}));
  await waitFor(()=>expect(signal).toBeDefined());
  await user.selectOptions(screen.getByLabelText('Scene language'),'hi');
  expect(signal?.aborted).toBe(true);
  expect(screen.queryByRole('list',{name:'Storyboard scenes'})).toBeNull();
  expect(create).not.toHaveBeenCalled();
});
