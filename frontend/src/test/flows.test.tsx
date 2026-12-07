import {beforeEach,expect,it,vi} from 'vitest';
import {render,screen,waitFor,fireEvent,act} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {MemoryRouter,Routes,Route} from 'react-router-dom';
import {QueryClientProvider} from '@tanstack/react-query';
import {SessionProvider,useAuth} from '../auth/Session';
import {makeQueryClient,AppRoutes} from '../app/App';
import {Templates} from '../features/templates/Templates';
import {InvitationForm} from '../features/invitations/InvitationPages';
import {RsvpForm,PublicInvitationPage} from '../features/sharing/PublicInvitation';
import {Image,PdfPreview} from '../components/UI';
import {setAppLanguage} from '../i18n/locale';
import {session} from '../api/client';
const json=(body:unknown,status=200)=>new Response(JSON.stringify(body),{status,headers:{'Content-Type':'application/json'}});
const template={id:1,templateCode:'ROYAL_GOLD',templateName:'Royal Gold',category:'Wedding',previewUrl:'/api/v1/templates/ROYAL_GOLD/preview'};
function wrap(element:React.ReactNode,path='/'){const client=makeQueryClient();return render(<QueryClientProvider client={client}><SessionProvider><MemoryRouter initialEntries={[path]}>{element}</MemoryRouter></SessionProvider></QueryClientProvider>);}
beforeEach(()=>{session.set(null);vi.stubGlobal('fetch',vi.fn().mockImplementation(()=>Promise.resolve(json([]))));URL.createObjectURL=vi.fn(()=> 'blob:test');URL.revokeObjectURL=vi.fn();});
it('creation retries retain key and frozen details and handle 202 without claiming completion',async()=>{
  session.set('jwt');let submissions=0;
  const fetcher=vi.fn().mockImplementation((path:string)=>Promise.resolve(path==='/api/v1/templates'?json([template]):path.includes('/preview')?new Response('png',{headers:{'Content-Type':'image/png'}}):++submissions===1?json({detail:'Retry later'},503):json({invitationId:12,status:'PROCESSING',pngUrl:null,pdfUrl:null},202)));
  vi.stubGlobal('fetch',fetcher);wrap(<InvitationForm/>);
  await screen.findByRole('option',{name:'Royal Gold'});
  const fields=document.querySelectorAll<HTMLInputElement>('input');
  for(const input of fields){if(input.name==='brideName')fireEvent.change(input,{target:{value:'Riya'}});if(input.name==='groomName')fireEvent.change(input,{target:{value:'Arjun'}});if(input.name==='weddingDate')fireEvent.change(input,{target:{value:'2099-02-15'}});if(input.name==='venue')fireEvent.change(input,{target:{value:'Palace'}});}
  fireEvent.change(screen.getByLabelText('Invitation design'),{target:{value:'ROYAL_GOLD'}});
  fireEvent.click(screen.getByRole('button',{name:'Generate invitation'}));await screen.findByRole('alert');
  expect(document.querySelector('input[name="venue"]')).toBeDisabled();
  fireEvent.click(screen.getByRole('button',{name:'Retry generation'}));expect(await screen.findByText(/still processing/)).toBeInTheDocument();
  const creates=fetcher.mock.calls.filter(c=>c[0]==='/api/v1/invitations');expect(creates).toHaveLength(2);
  expect(creates[0][1].headers.get('Idempotency-Key')).toBe(creates[1][1].headers.get('Idempotency-Key'));expect(creates[0][1].body).toBe(creates[1][1].body);
  vi.spyOn(window,'confirm').mockReturnValue(true);fireEvent.click(screen.getByRole('button',{name:'Start a new invitation'}));
  expect(document.querySelector('input[name="venue"]')).not.toBeDisabled();
  fireEvent.click(screen.getByRole('button',{name:'Generate invitation'}));await waitFor(()=>expect(fetcher.mock.calls.filter(c=>c[0]==='/api/v1/invitations')).toHaveLength(3));
  const third=fetcher.mock.calls.filter(c=>c[0]==='/api/v1/invitations')[2];expect(third[1].headers.get('Idempotency-Key')).not.toBe(creates[0][1].headers.get('Idempotency-Key'));
});
it('previews PDFs using an authorized temporary blob and releases it on close',async()=>{session.set('jwt');const fetcher=vi.fn().mockResolvedValue(new Response('pdf',{headers:{'Content-Type':'application/pdf'}}));vi.stubGlobal('fetch',fetcher);wrap(<PdfPreview path="/api/v1/invitations/1/pdf"/>);const user=userEvent.setup();await user.click(screen.getByRole('button',{name:'Preview PDF'}));expect(await screen.findByTitle('PDF invitation preview')).toHaveAttribute('src','blob:test');expect(fetcher.mock.calls[0][1].headers.get('Authorization')).toBe('Bearer jwt');await user.click(screen.getByRole('button',{name:'Close PDF preview'}));expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:test');});
it('guards a missing session and renders labeled login controls',async()=>{wrap(<AppRoutes/>,'/invitations');expect(await screen.findByRole('heading',{name:'Welcome back'})).toBeInTheDocument();expect(screen.getByLabelText('Email address')).toHaveAttribute('name','login');});
it('logs in, shows dashboard, logs out and clears private state',async()=>{const fetcher=vi.fn().mockImplementation((path:string)=>Promise.resolve(path.includes('/login')?json({accessToken:'jwt',expiresIn:900,tokenType:'Bearer'}):path.includes('/me')?json({id:1,displayName:'Riya',role:'CUSTOMER'}):json({content:[],totalElements:0,totalPages:0,number:0,size:10})));vi.stubGlobal('fetch',fetcher);wrap(<AppRoutes/>,'/login');const user=userEvent.setup();await user.type(screen.getByLabelText('Email address'),'riya@example.test');await user.type(screen.getByLabelText('Password'),'long-password');await user.click(screen.getByRole('button',{name:'Sign in'}));expect(await screen.findByRole('heading',{name:/Welcome, Riya/})).toBeInTheDocument();await user.click(screen.getByRole('button',{name:'Sign out'}));expect(await screen.findByRole('heading',{name:'Welcome back'})).toBeInTheDocument();expect(localStorage.length).toBe(0);});
it('renders empty and failed template states',async()=>{const first=wrap(<Templates/>);expect(await screen.findByText(/collection is being prepared/)).toBeInTheDocument();first.unmount();vi.stubGlobal('fetch',vi.fn().mockResolvedValue(json({detail:'Catalog unavailable'},500)));wrap(<Templates/>);expect(await screen.findByRole('alert')).toHaveTextContent('Catalog unavailable');});
it('loads real catalog entries and handles failed preview',async()=>{vi.stubGlobal('fetch',vi.fn().mockImplementation((path:string)=>Promise.resolve(path==='/api/v1/templates'?json([template]):json({detail:'Unavailable'},400))));wrap(<Templates/>);expect(await screen.findByRole('heading',{name:'Royal Gold'})).toBeInTheDocument();fireEvent.error(screen.getByRole('img'));expect(await screen.findByText(/Preview unavailable/)).toBeInTheDocument();});
it('serializes registration fields through the form',async()=>{const fetcher=vi.fn().mockResolvedValue(json({id:1,displayName:'Riya',role:'CUSTOMER'},201));vi.stubGlobal('fetch',fetcher);wrap(<AppRoutes/>,'/register');const user=userEvent.setup();await user.type(screen.getByLabelText('Your name'),'Riya');await user.type(screen.getByLabelText('Phone number'),'9876543210');await user.type(screen.getByLabelText('Email address'),'riya@example.test');await user.type(screen.getByLabelText('Password'),'long-password-123');await user.click(screen.getByRole('button',{name:'Create account'}));await waitFor(()=>expect(fetcher).toHaveBeenCalled());const sent=JSON.parse(fetcher.mock.calls[0][1].body);expect(Object.keys(sent).sort()).toEqual(['displayName','login','password','phoneNumber']);expect(sent.displayName).toBe('Riya');});
it('preserves invitation fields when generation fails and prevents concurrent submissions',async()=>{session.set('jwt');let rejectRequest:((value:Response)=>void)|undefined;const fetcher=vi.fn().mockImplementation((path:string)=>path==='/api/v1/templates'?Promise.resolve(json([template])):path.includes('/preview')?Promise.resolve(new Response('png',{headers:{'Content-Type':'image/png'}})):new Promise<Response>(resolve=>{rejectRequest=resolve;}));vi.stubGlobal('fetch',fetcher);wrap(<Routes><Route path="/new" element={<InvitationForm/>}/></Routes>,'/new');await screen.findByRole('option',{name:'Royal Gold'});fireEvent.change(screen.getByLabelText('Bride’s name'),{target:{value:'Riya'}});fireEvent.change(screen.getByLabelText('Groom’s name'),{target:{value:'Arjun'}});fireEvent.change(screen.getByLabelText('Wedding date'),{target:{value:'2099-02-15'}});fireEvent.change(screen.getByLabelText('Venue'),{target:{value:'Palace'}});fireEvent.change(screen.getByLabelText('Invitation design'),{target:{value:'ROYAL_GOLD'}});fireEvent.click(screen.getByRole('button',{name:'Generate invitation'}));expect(screen.getByRole('button',{name:'Please wait…'})).toBeDisabled();rejectRequest?.(json({detail:'Generation failed'},500));expect(await screen.findByRole('alert')).toHaveTextContent('Generation failed');expect(screen.getByLabelText('Bride’s name')).toHaveValue('Riya');});
it('edits only entered fields and retains omitted wedding details',async()=>{session.set('jwt');const fetcher=vi.fn().mockImplementation((path:string,options:RequestInit)=>Promise.resolve(path==='/api/v1/templates'?json([template]):options?.method==='PATCH'?json({detail:'Retry later'},500):json({id:1,templateCode:'ROYAL_GOLD',imageUrl:null})));vi.stubGlobal('fetch',fetcher);wrap(<Routes><Route path="/invitations/:id/edit" element={<InvitationForm edit/>}/></Routes>,'/invitations/1/edit');await screen.findByLabelText('Venue');fireEvent.change(screen.getByLabelText('Venue'),{target:{value:'New Palace'}});fireEvent.click(screen.getByRole('button',{name:'Save & regenerate'}));await screen.findByRole('alert');const patch=fetcher.mock.calls.find(call=>call[1]?.method==='PATCH');expect(JSON.parse(patch![1].body as string)).toEqual({venue:'New Palace'});});
it('fetches protected image blobs and revokes object URLs on cleanup',async()=>{session.set('jwt');const fetcher=vi.fn().mockResolvedValue(new Response('image',{headers:{'Content-Type':'image/png'}}));vi.stubGlobal('fetch',fetcher);const view=wrap(<Image path="/api/v1/invitations/1/image" auth alt="Private preview"/>);expect(await screen.findByAltText('Private preview')).toHaveAttribute('src','blob:test');expect(fetcher.mock.calls[0][1].headers.get('Authorization')).toBe('Bearer jwt');view.unmount();expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:test');});
it('public expired shares render a neutral unavailable state',async()=>{vi.stubGlobal('fetch',vi.fn().mockResolvedValue(json({detail:'Shared invitation not found'},404)));wrap(<Routes><Route path="/i/:token" element={<PublicInvitationPage/>}/></Routes>,'/i/opaque');expect(await screen.findByRole('heading',{name:'This invitation is unavailable'})).toBeInTheDocument();});
it('generic RSVP retries preserve key and body after a failed request',async()=>{const fetcher=vi.fn().mockImplementation(()=>Promise.resolve(json({detail:'Network uncertain'},500)));vi.stubGlobal('fetch',fetcher);wrap(<RsvpForm token="opaque" seats={5} personal={false}/>);const user=userEvent.setup();await user.type(screen.getByLabelText('Your name'),'Riya');await user.click(screen.getByRole('button',{name:'Send response'}));await screen.findByRole('alert');await user.click(screen.getByRole('button',{name:'Retry same response'}));await waitFor(()=>expect(fetcher).toHaveBeenCalledTimes(2));expect(fetcher.mock.calls[0][1].headers.get('Idempotency-Key')).toBe(fetcher.mock.calls[1][1].headers.get('Idempotency-Key'));expect(fetcher.mock.calls[0][1].body).toBe(fetcher.mock.calls[1][1].body);});
it('personalized RSVP decline sends zero attendees with no private guest details',async()=>{const fetcher=vi.fn().mockResolvedValue(json({id:1}));vi.stubGlobal('fetch',fetcher);wrap(<RsvpForm token="opaque" seats={2} personal/>);const user=userEvent.setup();await user.selectOptions(screen.getByLabelText('Will you join us?'),'DECLINED');expect(screen.queryByLabelText('Number attending')).not.toBeInTheDocument();await user.click(screen.getByRole('button',{name:'Send response'}));expect(await screen.findByRole('status')).toHaveTextContent('Thank you');expect(JSON.parse(fetcher.mock.calls[0][1].body)).toEqual({response:'DECLINED',attendeeCount:0});});
it('session expiry clears the active identity',async()=>{vi.useFakeTimers();vi.stubGlobal('fetch',vi.fn().mockResolvedValue(json({accessToken:'jwt',expiresIn:1})));function Probe(){const auth=useAuth();return <><span>{auth.token?'signed in':'signed out'}</span><button onClick={()=>void auth.login('x@y.test','secret')}>Start</button></>;}wrap(<Probe/>);await act(async()=>{fireEvent.click(screen.getByText('Start'));await vi.advanceTimersByTimeAsync(0);});expect(screen.getByText('signed in')).toBeInTheDocument();await act(async()=>{await vi.advanceTimersByTimeAsync(1001);});expect(screen.getByText('signed out')).toBeInTheDocument();vi.useRealTimers();});


const translations = [
  {app:'en',card:'hi',label:'Invitation language',button:'Generate invitation'},
  {app:'hi',card:'en',label:'निमंत्रण की भाषा',button:'निमंत्रण तैयार करें'},
] as const;

it.each(translations)('keeps the $app app and $card card language independent', async ({app,card,label,button}) => {
  setAppLanguage(app);
  try {
    session.set('jwt');
    const fetcher=vi.fn().mockImplementation((path:string)=>Promise.resolve(
      path==='/api/v1/templates'?json([template]):path.includes('/preview')?
        new Response('png',{headers:{'Content-Type':'image/png'}}):json({invitationId:12,status:'PROCESSING'},202)));
    vi.stubGlobal('fetch',fetcher);
    wrap(<InvitationForm/>);
    await screen.findByRole('option',{name:app==='hi'?'शाही सुनहरा विवाह':'Royal Gold'});
    for(const [name,value] of Object.entries({brideName:'प्रिया',groomName:'श्री Arjun',weddingDate:'2099-02-15',venue:'क्षेत्र Hall'})){
      fireEvent.change(document.querySelector(`input[name="${name}"]`)!,{target:{value}});
    }
    fireEvent.change(screen.getByLabelText(app==='hi'?'निमंत्रण का डिज़ाइन':'Invitation design'),{target:{value:'ROYAL_GOLD'}});
    fireEvent.change(screen.getByLabelText(label),{target:{value:card}});
    fireEvent.click(screen.getByRole('button',{name:button}));
    await waitFor(()=>expect(fetcher.mock.calls.some(call=>call[0]==='/api/v1/invitations')).toBe(true));
    const [,options]=fetcher.mock.calls.find(call=>call[0]==='/api/v1/invitations')!;
    expect(options.headers.get('Accept-Language')).toBe(app);
    expect(JSON.parse(options.body)).toMatchObject({language:card,brideName:'प्रिया',venue:'क्षेत्र Hall'});
  } finally { act(()=>setAppLanguage('en')); }
});
