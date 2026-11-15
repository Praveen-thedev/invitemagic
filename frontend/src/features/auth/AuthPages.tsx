import {Link,useNavigate,useLocation} from 'react-router-dom';
import {useAuth} from '../../auth/Session';
import {api} from '../../api/client';
import {Alert,Input,Submit,useAction,formValues,Notice} from '../../components/UI';
import {useQuery} from '@tanstack/react-query';
export function AuthPage({register=false}:{register?:boolean}){
  const auth=useAuth(),action=useAction(),navigate=useNavigate(),location=useLocation();
  const destination=typeof location.state?.from==='string'&&location.state.from.startsWith('/')&&!location.state.from.startsWith('//')?location.state.from:'/dashboard';
  return <section className="auth-layout"><div className="auth-story"><p className="eyebrow">A beautiful beginning</p><h1>Your celebration.<br/><em>Thoughtfully shared.</em></h1><p>Make something personal, bring your people together, and leave room for the magic.</p><div className="seal" aria-hidden="true">I M</div></div><div className="panel auth-form"><p className="eyebrow">InviteMagic</p><h2>{register?'Begin your story':'Welcome back'}</h2><p>{register?'Create your account to start celebrating.':'Sign in to your invitations and guest list.'}</p><Notice>{auth.notice}</Notice><Alert error={action.error}/>
    <form onSubmit={e=>{e.preventDefault();const values=formValues(e.currentTarget);void action.run(async()=>{if(register){await api.register({login:values.login,password:values.password,displayName:values.displayName,phoneNumber:values.phoneNumber});navigate('/login',{state:{registered:true}});}else{await auth.login(values.login,values.password);navigate(destination,{replace:true});}});}}>
      {register&&<><Input label="Your name" name="displayName" required maxLength={150} autoComplete="name"/><Input label="Phone number" name="phoneNumber" required pattern="\+?[0-9]{10,15}" autoComplete="tel" placeholder="+919876543210"/></>}
      <Input label="Email address" name="login" type="email" required maxLength={190} autoComplete="username"/>
      <Input label="Password" name="password" type="password" required minLength={register?12:1} maxLength={64} pattern={register?'[\x20-\x7E]{12,64}':undefined} autoComplete={register?'new-password':'current-password'}/>
      {register&&<small>Use 12–64 printable characters. Existing customer profiles cannot be claimed by phone.</small>}
      {!register&&location.state?.registered&&<Notice>Your account is ready. Sign in to continue.</Notice>}
      <Submit busy={action.pending}>{register?'Create account':'Sign in'}</Submit>
    </form><p>{register?'Already celebrating with us?':'New to InviteMagic?'} <Link to={register?'/login':'/register'}>{register?'Sign in':'Create an account'}</Link></p><small>For your privacy, you’ll sign in again after a reload or when your session expires.</small></div></section>;
}
export function Account(){const auth=useAuth();const profile=useQuery({queryKey:['me'],queryFn:api.me});return <section className="panel narrow"><p className="eyebrow">Your account</p><h1>{profile.data?.displayName||'Account'}</h1><Alert error={profile.error}/>{profile.data&&<p>Account #{profile.data.id} · {profile.data.role}</p>}<p>Your session stays only in this browser tab’s memory. Signing out removes private cached data from this app.</p><button onClick={auth.logout}>Sign out</button></section>;}
