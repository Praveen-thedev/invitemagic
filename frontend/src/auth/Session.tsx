import {translate} from '../i18n/locale';
import {createContext,useContext,useEffect,useState,useCallback,useRef,type ReactNode} from 'react';
import {useQueryClient} from '@tanstack/react-query';
import {api,session} from '../api/client';
import type {Token} from '../types/api';
interface Auth {token:string|null;notice:string;login:(login:string,password:string)=>Promise<void>;logout:()=>void}
const Context=createContext<Auth|null>(null);
export function SessionProvider({children}:{children:ReactNode}){
  const [token,setToken]=useState<string|null>(null),[notice,setNotice]=useState('');
  const timer=useRef<ReturnType<typeof setTimeout>|undefined>(undefined);
  const client=useQueryClient();
  const end=useCallback((expired=false)=>{clearTimeout(timer.current);session.set(null);setToken(null);setNotice(expired?translate("ui.yourSessionExpiredPleaseSignInAgain"):'');void client.cancelQueries();client.clear();},[client]);
  const accept=(result:Token)=>{end();session.set(result.accessToken);setToken(result.accessToken);timer.current=setTimeout(()=>end(true),result.expiresIn*1000);};
  useEffect(()=>{session.onExpired(()=>end(true));return()=>{session.onExpired(null);clearTimeout(timer.current);session.set(null);};},[end]);
  return <Context.Provider value={{token,notice,login:async(login,password)=>accept(await api.login(login,password)),logout:()=>end()}}>{children}</Context.Provider>;
}
export function useAuth(){const value=useContext(Context);if(!value)throw new Error('Session provider missing');return value;}
