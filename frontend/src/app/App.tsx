import {translate,setAppLanguage,useLocale,type Language} from '../i18n/locale';
import {Component,type ReactNode,useEffect,useState} from 'react';
import {BrowserRouter,Routes,Route,Link,NavLink,Navigate,Outlet,useLocation,useNavigate} from 'react-router-dom';
import {QueryClient,QueryClientProvider,useQueryClient} from '@tanstack/react-query';
import {SessionProvider,useAuth} from '../auth/Session';
import {AuthPage,Account} from '../features/auth/AuthPages';
import {Templates,TemplateDetail} from '../features/templates/Templates';
import {InvitationList,InvitationDetail,InvitationOverview,InvitationCinematicStudio,InvitationForm} from '../features/invitations/InvitationPages';
import {InvitationStudioPage,StudioEntry} from '../features/studio/InvitationStudioPage';
import {CheckoutPage,OrderHistory} from '../features/billing/CheckoutPage';
import {Guests} from '../features/guests/Guests';
import {RsvpManagement} from '../features/rsvp/RsvpManagement';
import {PublicInvitationPage} from '../features/sharing/PublicInvitation';
import {InvitationWebsite} from '../features/microsite/WebsiteEditor';
import {PublicWeddingWebsite} from '../features/microsite/WeddingWebsite';
import {websiteUnsavedKey} from '../features/microsite/micrositeApi';
export function makeQueryClient(){
  const client=new QueryClient({defaultOptions:{queries:{retry:false,refetchOnWindowFocus:false,staleTime:15000},mutations:{retry:false}}});
  client.setQueryDefaults([websiteUnsavedKey],{gcTime:Infinity});
  return client;
}
function WebsiteExitWarning(){
  const client=useQueryClient();
  useEffect(()=>{
    const warn=(event:BeforeUnloadEvent)=>{
      if(client.getQueriesData({queryKey:[websiteUnsavedKey]}).some(([,draft])=>!!draft))event.preventDefault();
    };
    window.addEventListener('beforeunload',warn);
    return ()=>window.removeEventListener('beforeunload',warn);
  },[client]);
  return null;
}
export function Protected(){const {token}=useAuth(),location=useLocation();return token?<Outlet/>:<Navigate to="/login" replace state={{from:location.pathname+location.search}}/>;}
function LegacyLinks(){const navigate=useNavigate();useEffect(()=>{const [screen,value='']=window.location.hash.slice(1).split('/');const routes:Record<string,string>={catalog:'/templates',login:'/login',invitations:'/invitations',preview:`/templates/${value}`,create:`/invitations/new?template=${value}`,guests:`/invitations/${value}/guests`};if(routes[screen])navigate(routes[screen],{replace:true});},[navigate]);return null;}
function Layout(){const {language,t}=useLocale();const {token,logout}=useAuth(),location=useLocation();const guestDocument=/^\/[ig]\//.test(location.pathname);const [invalidRoute,setInvalidRoute]=useState('');useEffect(()=>{window.scrollTo(0,0);document.querySelector<HTMLElement>('main')?.focus();},[location.pathname]);return <><a className="skip-link" href="#main">{t("ui.skipToContent")}</a><header className="site-header"><Link reloadDocument={guestDocument} className="brand" to="/" aria-label={t("ui.invitemagicHome")}><span className="brand-mark" aria-hidden="true">✧</span>InviteMagic<small>{t("ui.brandTagline")}</small></Link><nav aria-label={t("ui.mainNavigation")}><NavLink reloadDocument={guestDocument} to="/templates">{t("ui.theCollection")}</NavLink>{token?<><NavLink reloadDocument={guestDocument} to="/dashboard">{t("ui.dashboard")}</NavLink><NavLink reloadDocument={guestDocument} to="/invitations">{t("ui.invitations")}</NavLink><NavLink reloadDocument={guestDocument} to="/orders">{t('billing.history')}</NavLink><NavLink reloadDocument={guestDocument} to="/account">{t("ui.account")}</NavLink><button className="quiet" onClick={logout}>{t("ui.signOut")}</button></>:<><NavLink reloadDocument={guestDocument} to="/login">{t("ui.signIn")}</NavLink><Link reloadDocument={guestDocument} className="button small" to="/register">{t("ui.getStarted")}</Link></>}<label className="language-switch"><span className="sr-only">{t('app.language')}</span><select aria-label={t('app.language')} value={language} onChange={event=>setAppLanguage(event.target.value as Language)}><option value="en" lang="en">English</option><option value="hi" lang="hi">हिन्दी</option></select></label></nav></header><main id="main" tabIndex={-1}
  onInputCapture={()=>setInvalidRoute('')}
  onInvalidCapture={event=>{
    if(language!=='hi')return;
    event.preventDefault();
    const control=event.target;
    if((control instanceof HTMLInputElement||control instanceof HTMLSelectElement||control instanceof HTMLTextAreaElement)
        &&control.form?.querySelector('input:invalid, select:invalid, textarea:invalid')===control){
      setInvalidRoute(location.key);
      control.focus();
    }
  }}>
  {language==='hi'&&invalidRoute===location.key&&<p className="alert" role="alert">{t('form.invalid')}</p>}
  <Outlet/></main><footer><Link reloadDocument={guestDocument} className="brand" to="/">InviteMagic</Link><p>{t("ui.aLittleMorePersonalALittleMoreMagical")}</p><small>{t("ui.thoughtfullyMadeForTheMomentsThatMatter")}</small></footer></>;}
function Landing(){
  const {t}=useLocale();return <><section className="hero"><div><p className="eyebrow">{t("ui.forTheBeginningOfForever")}</p><h1>{t("ui.anInvitation")}<br/>{t("ui.aFeeling")}<br/><em>{t("ui.yourStory")}</em></h1><p className="lede">{t("ui.beautifulWeddingInvitationsThoughtfullySharedWithThePeople")}</p><div className="actions"><Link className="button" to="/templates">{t("ui.findYourInvitation")}{" "}<span aria-hidden="true">↗</span></Link><Link className="text-link" to="/register">{t("ui.startYourCelebration")}</Link></div><p className="hero-caption">{t("ui.createBeautifullySharePersonallyCelebrateTogether")}</p></div><div className="hero-art" aria-hidden="true"><div className="arch arch-back"/><div className="arch arch-card"><span className="ornament">✧</span><p>{t("ui.withLoveJoy")}</p><h2>{t("ui.theBeginning")}<br/>{t("ui.ofABeautiful")}<br/><em>{t("ui.forever")}</em></h2><div className="fine-rule"/><p>{t("ui.aMomentWorthSharing")}</p><span className="ornament">❧</span></div><span className="floating-note">{t("ui.madeForYourMoment")}</span></div></section><section className="steps"><div><span>{t("ui.01MakeItYours")}</span><h2>{t("ui.aDesignThatFeelsLikeYou")}</h2><p>{t("ui.exploreTheCollectionAddYourWeddingDetailsAnd")}</p></div><div><span>{t("ui.02BringThemCloser")}</span><h2>{t("ui.aPersonalInvitation")}</h2><p>{t("ui.gatherYourGuestsAndGiveEveryPersonA")}</p></div><div><span>{t("ui.03CelebrateTogether")}</span><h2>{t("ui.allTheLittleDetailsTogether")}</h2><p>{t("ui.followRepliesAndMakeRoomForEveryoneJoining")}</p></div></section></>;}
export function AppRoutes(){
  const {t}=useLocale();return <Routes><Route path="w/:slug" element={<PublicWeddingWebsite/>}/><Route element={<Layout/>}><Route index element={<Landing/>}/><Route path="templates" element={<Templates/>}/><Route path="templates/:code" element={<TemplateDetail/>}/><Route path="login" element={<AuthPage/>}/><Route path="register" element={<AuthPage register/>}/><Route path="i/:token" element={<PublicInvitationPage/>}/><Route path="g/:token" element={<PublicInvitationPage personal/>}/><Route element={<Protected/>}><Route path="dashboard" element={<InvitationList dashboard/>}/><Route path="account" element={<Account/>}/><Route path="orders" element={<OrderHistory/>}/><Route path="checkout/:draft" element={<CheckoutPage/>}/><Route path="invitations" element={<InvitationList/>}/><Route path="invitations/new" element={<InvitationForm/>}/><Route path="invitations/new/studio" element={<StudioEntry/>}/><Route path="invitations/studio/:draftId/:step" element={<InvitationStudioPage/>}/><Route path="invitations/:id" element={<InvitationDetail/>}><Route index element={<InvitationOverview/>}/><Route path="cinematic" element={<InvitationCinematicStudio/>}/><Route path="website" element={<InvitationWebsite/>}/></Route><Route path="invitations/:id/edit" element={<InvitationForm edit/>}/><Route path="invitations/:id/guests" element={<Guests/>}/><Route path="invitations/:id/rsvps" element={<RsvpManagement/>}/></Route><Route path="*" element={<section className="empty"><h1>{t("ui.thisPageIsntAvailable")}</h1><Link to="/">{t("ui.returnHome")}</Link></section>}/></Route></Routes>;}
class ErrorBoundary extends Component<{children:ReactNode},{failed:boolean}>{state={failed:false};static getDerivedStateFromError(){return {failed:true};}render(){const t=translate;return this.state.failed?<main><h1>{t("ui.somethingWentWrong")}</h1><p>{t("ui.pleaseReloadThisPageYouMayNeedTo")}</p><a href="/">{t("ui.returnHome")}</a></main>:this.props.children;}}
const queryClient=makeQueryClient();
export default function App(){return <ErrorBoundary><QueryClientProvider client={queryClient}><SessionProvider><BrowserRouter><WebsiteExitWarning/><LegacyLinks/><AppRoutes/></BrowserRouter></SessionProvider></QueryClientProvider></ErrorBoundary>;}
