import {QueryClientProvider} from '@tanstack/react-query';
import {render,screen} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {afterEach,beforeEach,expect,it,vi} from 'vitest';
import {session} from '../../api/client';
import {makeQueryClient} from '../../app/App';
import {setAppLanguage} from '../../i18n/locale';
import {InvitationMessaging,whatsappUrl} from './InvitationMessaging';

const json=(body:unknown,status=200)=>new Response(JSON.stringify(body),{status});
const caption='प्रिया और Rahul\nखुशियों में आपका स्वागत है 💌';
const hashtag='#शुभविवाह';
const shareText=caption+'\n\n'+hashtag;
const saved={
  id:2,language:'hi-Latn',tone:'SIMPLE',caption,hashtag,shareText,version:0,
  createdAt:'2026-11-24T15:00:00Z',updatedAt:'2026-11-24T15:00:00Z',
};

beforeEach(()=>session.set('fixture'));
afterEach(()=>{session.set(null);setAppLanguage('en');vi.unstubAllGlobals();});

function open() {
  return render(<QueryClientProvider client={makeQueryClient()}><InvitationMessaging id="1"/></QueryClientProvider>);
}

it('previews, edits, saves and copies Unicode text using a single WhatsApp encoding',async()=>{
  const user=userEvent.setup();
  const copy=vi.spyOn(navigator.clipboard,'writeText').mockResolvedValue();
  const fetcher=vi.fn().mockImplementation((path:string,options:RequestInit)=>{
    if(options.method==='PUT')return Promise.resolve(json(saved));
    if(path.endsWith('/preview'))return Promise.resolve(json({caption:'Preview',hashtagSuggestions:[hashtag]}));
    return Promise.resolve(json({},404));
  });
  vi.stubGlobal('fetch',fetcher);
  open();
  await user.selectOptions(screen.getByLabelText('Message language'),'hi-Latn');
  await user.selectOptions(await screen.findByLabelText('Tone'),'SIMPLE');
  await user.click(screen.getByRole('button',{name:'Generate caption preview'}));
  await user.click(await screen.findByRole('button',{name:hashtag}));
  await user.clear(screen.getByLabelText('Caption'));
  await user.paste(caption);
  await user.click(screen.getByRole('button',{name:'Save message'}));
  expect(await screen.findByText('Message saved.')).toBeInTheDocument();
  const save=fetcher.mock.calls.find(c=>c[1].method==='PUT')!;
  expect(save[0]).toBe('/api/v1/invitations/1/messages/hi-Latn');
  expect(JSON.parse(save[1].body)).toEqual({tone:'SIMPLE',caption,hashtag});
  await user.click(screen.getByRole('button',{name:'Copy saved message'}));
  expect(copy).toHaveBeenCalledWith(shareText);
  const url=new URL(screen.getByRole('link',{name:'Open text in WhatsApp'}).getAttribute('href')!);
  expect(url.origin).toBe('https://wa.me');
  expect(url.hash).toBe('');
  expect(url.searchParams.get('text')).toBe(shareText);
  expect(whatsappUrl('two words\n#')).toContain('two%20words%0A%23');
});

it('keeps a localized draft after a conflict and sends the version it was based on',async()=>{
  setAppLanguage('hi');
  const user=userEvent.setup();
  const fetcher=vi.fn().mockImplementation((_path:string,options:RequestInit)=>Promise.resolve(
    options.method==='PUT'?json({detail:'संदेश बदल गया है।'},409):json({...saved,language:'en'})));
  vi.stubGlobal('fetch',fetcher);
  open();
  const field=await screen.findByLabelText('संदेश',{exact:true});
  await user.clear(field);
  await user.type(field,'Draft with an old version');
  await user.click(screen.getByRole('button',{name:'संदेश सहेजें'}));
  expect(await screen.findByRole('alert')).toHaveTextContent('संदेश बदल गया है।');
  expect(field).toHaveValue('Draft with an old version');
  const save=fetcher.mock.calls.find(c=>c[1].method==='PUT')!;
  expect(JSON.parse(save[1].body).version).toBe(0);
  expect(save[1].headers.get('Accept-Language')).toBe('hi');
});
