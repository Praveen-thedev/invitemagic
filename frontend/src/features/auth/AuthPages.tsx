import {statusLabel,useLocale} from '../../i18n/locale';
import {Link,useNavigate,useLocation} from 'react-router-dom';
import {useAuth} from '../../auth/Session';
import {api} from '../../api/client';
import {Alert,Input,Submit,useAction,formValues,Notice} from '../../components/UI';
import {useQuery} from '@tanstack/react-query';
export function AuthPage({register=false}:{register?:boolean}){
  const {t}=useLocale();
  const auth=useAuth(),action=useAction(),navigate=useNavigate(),location=useLocation();
  const destination=typeof location.state?.from==='string'&&location.state.from.startsWith('/')&&!location.state.from.startsWith('//')?location.state.from:'/dashboard';
  return <section className="auth-layout"><div className="auth-story"><p className="eyebrow">{t("ui.aBeautifulBeginning")}</p><h1>{t("ui.yourCelebration")}<br/><em>{t("ui.thoughtfullyShared")}</em></h1><p>{t("ui.makeSomethingPersonalBringYourPeopleTogetherAnd")}</p><div className="seal" aria-hidden="true">I M</div></div><div className="panel auth-form"><p className="eyebrow">InviteMagic</p><h2>{register?t("ui.beginYourStory"):t("ui.welcomeBack")}</h2><p>{register?t("ui.createYourAccountToStartCelebrating"):t("ui.signInToYourInvitationsAndGuestList")}</p><Notice>{auth.notice}</Notice><Alert error={action.error}/>
    <form onSubmit={e=>{e.preventDefault();const values=formValues(e.currentTarget);void action.run(async()=>{if(register){await api.register({login:values.login,password:values.password,displayName:values.displayName,phoneNumber:values.phoneNumber});navigate('/login',{state:{registered:true}});}else{await auth.login(values.login,values.password);navigate(destination,{replace:true});}});}}>
      {register&&<><Input label={t("ui.yourName")} name="displayName" required maxLength={150} autoComplete="name"/><Input label={t("ui.phoneNumber")} name="phoneNumber" required pattern="\+?[0-9]{10,15}" autoComplete="tel" placeholder="+919876543210"/></>}
      <Input label={t("ui.emailAddress")} name="login" type="email" required maxLength={190} autoComplete="username"/>
      <Input label={t("ui.password")} name="password" type="password" required minLength={register?12:1} maxLength={64} pattern={register?'[\x20-\x7E]{12,64}':undefined} autoComplete={register?'new-password':'current-password'}/>
      {register&&<small>{t("ui.use1264PrintableCharactersExistingCustomerProfiles")}</small>}
      {!register&&location.state?.registered&&<Notice>{t("ui.yourAccountIsReadySignInToContinue")}</Notice>}
      <Submit busy={action.pending}>{register?t("ui.createAccount"):t("ui.signIn")}</Submit>
    </form><p>{register?t("ui.alreadyCelebratingWithUs"):t("ui.newToInvitemagic")} <Link to={register?'/login':'/register'}>{register?t("ui.signIn"):t("ui.createAnAccount")}</Link></p><small>{t("ui.forYourPrivacyYoullSignInAgainAfter")}</small></div></section>;
}
export function Account(){
  const {language,t}=useLocale();const auth=useAuth();const profile=useQuery({queryKey:['me'],queryFn:api.me});return <section className="panel narrow"><p className="eyebrow">{t("ui.yourAccount")}</p><h1>{profile.data?.displayName||t("ui.account")}</h1><Alert error={profile.error}/>{profile.data&&<p>{t("ui.accountNumber")}{profile.data.id} · {statusLabel(profile.data.role,language)}</p>}<p>{t("ui.yourSessionStaysOnlyInThisBrowserTabs")}</p><button onClick={auth.logout}>{t("ui.signOut")}</button></section>;}
