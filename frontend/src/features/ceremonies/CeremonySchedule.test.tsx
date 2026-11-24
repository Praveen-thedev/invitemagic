import {QueryClientProvider} from '@tanstack/react-query';
import {fireEvent,render,screen,waitFor,within} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {afterEach,beforeEach,expect,it,vi} from 'vitest';
import {session} from '../../api/client';
import {makeQueryClient} from '../../app/App';
import {setAppLanguage} from '../../i18n/locale';
import type {Ceremony,CeremonySchedule as Schedule} from '../../types/api';
import {CeremonySchedule} from './CeremonySchedule';

const primary = {date:'2099-02-15',venue:'Main Venue',city:'Delhi'};
const first:Ceremony = {
  id:11,version:0,displayOrder:0,ceremonyType:'HALDI',title:'हल्दी 💌',ceremonyDate:'2099-02-14',
  startTime:'09:30',endTime:'10:30',venueName:null,venueAddress:null,city:null,mapUrl:null,
  dressCode:null,description:null,themeCode:'future-theme',createdAt:'2026-11-24T12:00:00Z',updatedAt:'2026-11-24T12:00:00Z',
};
const second:Ceremony = {...first,id:12,displayOrder:1,title:'Reception',ceremonyType:'RECEPTION'};
const response = (body:unknown,status=200) => new Response(JSON.stringify(body),{status});
const snapshot = (scheduleVersion:number,...ceremonies:Ceremony[]):Schedule => ({scheduleVersion,primary,ceremonies});
const button = (name:string) => screen.getByRole('button',{name});

function open() {
  return render(<QueryClientProvider client={makeQueryClient()}><CeremonySchedule id="1" eventId={2}/></QueryClientProvider>);
}

beforeEach(()=>session.set('test-token'));
afterEach(()=>{session.set(null);setAppLanguage('en');vi.unstubAllGlobals();vi.restoreAllMocks();});

it('loads an empty schedule, confirms copy-primary and submits only once',async()=>{
  const user = userEvent.setup();
  let completeLoad: (value:Response)=>void = ()=>{};
  let completeWrite: (value:Response)=>void = ()=>{};
  const fetcher = vi.fn((_path:string,options:RequestInit)=>new Promise<Response>(resolve=>{
    if (options.method==='POST') completeWrite=resolve;
    else completeLoad=resolve;
  }));
  vi.stubGlobal('fetch',fetcher);
  const confirm = vi.spyOn(window,'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true);
  open();
  expect(screen.getByRole('status')).toBeVisible();
  await waitFor(()=>expect(fetcher).toHaveBeenCalled());
  completeLoad(response(snapshot(0)));
  expect(await screen.findByText('No ceremonies have been added.')).toBeVisible();
  await user.click(button('Copy primary details'));
  expect(screen.queryByLabelText('Ceremony title')).toBeNull();
  await user.click(button('Copy primary details'));
  expect(confirm).toHaveBeenCalledTimes(2);
  expect(screen.getByLabelText('Ceremony title')).toHaveValue('Wedding');
  expect(screen.getByLabelText('Ceremony date')).toHaveValue(primary.date);
  expect(screen.getByLabelText('Venue name')).toHaveValue(primary.venue);
  expect(screen.getByLabelText('City')).toHaveValue(primary.city);
  await user.click(button('Save ceremony'));
  expect(screen.getByLabelText('Ceremony title')).toBeDisabled();
  fireEvent.submit(screen.getByLabelText('Ceremony title').closest('form')!);
  const writes = fetcher.mock.calls.filter(([,options])=>options.method==='POST');
  expect(writes).toHaveLength(1);
  expect(JSON.parse(String(writes[0][1].body))).toMatchObject({scheduleVersion:0,title:'Wedding',ceremonyType:'WEDDING'});
  completeWrite(response(snapshot(1,{...first,title:'Wedding'}),201));
  expect(await screen.findByText('Schedule saved.')).toBeVisible();
});

it('edits, reorders and deletes using the server versions',async()=>{
  const user = userEvent.setup();
  vi.spyOn(window,'confirm').mockReturnValue(true);
  const edited = {...first,title:'<em>New ceremony</em>',version:1};
  const fetcher = vi.fn((path:string,options:RequestInit)=>{
    if (options.method==='DELETE') return Promise.resolve(response(snapshot(5,{...second,displayOrder:0})));
    if (path.endsWith('/order')) return Promise.resolve(response(snapshot(4,{...second,displayOrder:0,version:2},{...edited,displayOrder:1,version:3})));
    if (options.method==='PUT') return Promise.resolve(response(snapshot(3,edited,second)));
    return Promise.resolve(response(snapshot(2,first,second)));
  });
  vi.stubGlobal('fetch',fetcher);
  open();
  const haldi = await screen.findByRole('article',{name:first.title});
  await user.click(within(haldi).getByRole('button',{name:'Edit ceremony'}));
  await user.clear(screen.getByLabelText('Ceremony title'));
  await user.paste(edited.title);
  await user.click(button('Save ceremony'));
  const updated = await screen.findByRole('article',{name:edited.title});
  expect(updated.querySelector('em')).toBeNull();
  await user.click(within(updated).getByRole('button',{name:'Move down'}));
  await waitFor(()=>expect(screen.getAllByRole('article').map(row=>row.getAttribute('aria-label'))).toEqual([second.title,edited.title]));
  await user.click(within(updated).getByRole('button',{name:'Delete ceremony'}));
  await waitFor(()=>expect(screen.queryByRole('article',{name:edited.title})).toBeNull());
  const [,edit,order,remove] = fetcher.mock.calls;
  expect(JSON.parse(String(edit[1].body))).toMatchObject({scheduleVersion:2,version:0,themeCode:'future-theme'});
  expect(JSON.parse(String(order[1].body))).toEqual({scheduleVersion:3,ceremonyIds:[12,11]});
  expect(remove[0]).toContain('/11?scheduleVersion=4&version=3');
});

it('preserves the Hindi draft through reload and requires an explicit choice to use the latest version',async()=>{
  setAppLanguage('hi');
  const user = userEvent.setup();
  let written = false;
  const fetcher = vi.fn((_path:string,options:RequestInit)=>{
    if (options.method==='PUT') {
      if (written) return Promise.resolve(response(snapshot(4,{...first,title:'मेरा ड्राफ़्ट',version:2})));
      written = true;
      return Promise.resolve(response({detail:'कार्यक्रम बदल गया है।'},409));
    }
    return Promise.resolve(response(written ? snapshot(3,{...first,title:'नया सहेजा हुआ शीर्षक',version:1}) : snapshot(2,first)));
  });
  vi.stubGlobal('fetch',fetcher);
  open();
  expect(await screen.findByRole('heading',{name:'समारोहों का कार्यक्रम'})).toBeVisible();
  const edit = await screen.findByRole('button',{name:'समारोह संपादित करें'});
  await user.click(edit);
  const title = screen.getByLabelText('समारोह का शीर्षक');
  await user.clear(title);
  await user.paste('मेरा ड्राफ़्ट');
  await user.click(button('समारोह सहेजें'));
  expect(await screen.findByRole('alert')).toHaveTextContent('कार्यक्रम बदल गया है।');
  await user.click(button('कार्यक्रम दोबारा लोड करें'));
  expect(await screen.findByRole('article',{name:'नया सहेजा हुआ शीर्षक'})).toBeVisible();
  expect(title).toHaveValue('मेरा ड्राफ़्ट');
  expect(fetcher.mock.calls.filter(([,options])=>options.method==='PUT')).toHaveLength(1);
  await user.click(await screen.findByRole('button',{name:'ड्राफ़्ट रखें और नया संस्करण इस्तेमाल करें'}));
  await user.click(button('समारोह सहेजें'));
  expect(await screen.findByRole('article',{name:'मेरा ड्राफ़्ट'})).toBeVisible();
  const writes = fetcher.mock.calls.filter(([,options])=>options.method==='PUT');
  expect(writes.map(([,options])=>JSON.parse(String(options.body)).scheduleVersion)).toEqual([2,3]);
  expect(writes[0][1].headers).toBeInstanceOf(Headers);
  expect((writes[0][1].headers as Headers).get('Accept-Language')).toBe('hi');
});

it('rejects unsupported local times and map schemes before sending',async()=>{
  const user = userEvent.setup();
  const fetcher = vi.fn(()=>Promise.resolve(response(snapshot(0))));
  vi.stubGlobal('fetch',fetcher);
  open();
  await user.click(await screen.findByRole('button',{name:'Add ceremony'}));
  await user.type(screen.getByLabelText('Ceremony title'),'Example');
  fireEvent.change(screen.getByLabelText('Ceremony date'),{target:{value:'2099-02-14'}});
  fireEvent.change(screen.getByLabelText('Start time'),{target:{value:'22:00'}});
  fireEvent.change(screen.getByLabelText('End time'),{target:{value:'02:00'}});
  await user.click(button('Save ceremony'));
  expect(screen.getByRole('alert')).toHaveTextContent('end time later on the same day');
  fireEvent.change(screen.getByLabelText('End time'),{target:{value:'23:00'}});
  await user.type(screen.getByLabelText('Map link (HTTPS)'),'javascript:alert(1)');
  await user.click(button('Save ceremony'));
  expect(screen.getByRole('alert')).toHaveTextContent('HTTPS map link');
  expect(fetcher).toHaveBeenCalledTimes(1);
});

it('allows retrying a failed load',async()=>{
  const user = userEvent.setup();
  const fetcher = vi.fn().mockResolvedValueOnce(response({detail:'Temporary error'},503))
    .mockResolvedValueOnce(response(snapshot(0)));
  vi.stubGlobal('fetch',fetcher);
  open();
  expect(await screen.findByRole('alert')).toHaveTextContent('Temporary error');
  await user.click(button('Reload schedule'));
  expect(await screen.findByText('No ceremonies have been added.')).toBeVisible();
});
