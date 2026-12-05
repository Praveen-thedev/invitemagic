import {useLocale,translate} from '../i18n/locale';
import {useEffect,useRef,useState,type ReactNode,type InputHTMLAttributes} from 'react';
import {Link} from 'react-router-dom';
import {blob,download,ApiError} from '../api/client';
import {useAuth} from '../auth/Session';
export function Alert({error}:{error:unknown}){if(!error)return null;return <div className="alert" role="alert">{error instanceof Error?error.message:String(error)}</div>;}
export function Notice({children}:{children:ReactNode}){return children?<p className="notice" role="status">{children}</p>:null;}
export function Heading({eyebrow,title,children}:{eyebrow?:string;title:string;children?:ReactNode}){return <header className="page-heading"><div>{eyebrow&&<p className="eyebrow">{eyebrow}</p>}<h1>{title}</h1></div>{children}</header>;}
export function Loading(){
  const {t}=useLocale();return <p role="status" className="loading">{t("ui.aLittleMoment")}</p>;}
export function Empty({children}:{children:ReactNode}){return <div className="empty">{children}</div>;}
export function Input({label,...props}:InputHTMLAttributes<HTMLInputElement>&{label:string}){return <label className="field"><span>{label}</span><input {...props}/></label>;}
export function Field({label,children}:{label:string;children:ReactNode}){return <label className="field"><span>{label}</span>{children}</label>;}
export function Submit({busy,children}:{busy:boolean;children:ReactNode}){
  const {t}=useLocale();return <button className="button" type="submit" disabled={busy}>{busy?t("ui.pleaseWait"):children}</button>;}
export function useAction(){
  const [pending,setPending]=useState(false),[error,setError]=useState<unknown>(null),[message,setMessage]=useState('');
  const active=useRef(false);
  async function run<T>(work:()=>Promise<T>,success?:(value:T)=>void){if(active.current)return;active.current=true;setPending(true);setError(null);setMessage('');try{const value=await work();success?.(value);return value;}catch(e){setError(e);}finally{active.current=false;setPending(false);}}
  return {pending,error,message,setMessage,run,clearError:()=>setError(null)};
}
export function Pagination({page,total,onChange}:{page:number;total:number;onChange:(page:number)=>void}){
  const {t}=useLocale();return <nav aria-label={t("ui.pagination")} className="pagination"><button disabled={page===0} onClick={()=>onChange(page-1)}>{t("ui.previous")}</button><span>{t('nav.page',{page:page+1,total:Math.max(1,total)})}</span><button disabled={page+1>=total} onClick={()=>onChange(page+1)}>{t("ui.next")}</button></nav>;}
export function InvitationNav({id,includeInvitation=true}:{id:string;includeInvitation?:boolean}){
  const {t}=useLocale();return <nav className="tabs" aria-label={t("ui.invitationTools")}>{includeInvitation&&<Link to={`/invitations/${id}`}>{t("ui.invitation")}</Link>}<Link to={`/invitations/${id}/edit`}>{t("ui.editDesign")}</Link><Link to={`/invitations/${id}/guests`}>{t("ui.guestList")}</Link><Link to={`/invitations/${id}/rsvps`}>{t("ui.rsvps")}</Link></nav>;}
export function Image({path,auth=false,alt}:{path:string;auth?:boolean;alt:string}){
  const {t}=useLocale();
  const {token}=useAuth();const [media,setMedia]=useState<{path:string;token:string|null;url:string;failed:boolean}|null>(null);
  const current=media?.path===path&&media.token===token?media:null;
  useEffect(()=>{const controller=new AbortController();let objectUrl='';
    blob(path,auth,controller.signal).then(result=>{if(!result.blob.type.startsWith('image/'))throw new ApiError(400,translate("ui.previewUnavailable"));if(!controller.signal.aborted){objectUrl=URL.createObjectURL(result.blob);setMedia({path,token,url:objectUrl,failed:false});}}).catch(()=>{if(!controller.signal.aborted)setMedia({path,token,url:'',failed:true});});
    return()=>{controller.abort();if(objectUrl)URL.revokeObjectURL(objectUrl);};},[path,auth,token]);
  return <div className="image-frame">{current?.url?<img src={current.url} alt={alt}/>:<div className="preview-fallback" role="status"><span aria-hidden="true">✧</span>{current?.failed?t("ui.previewUnavailableYouCanTryAgainLater"):t("ui.preparingYourPreview")}</div>}</div>;
}
export function Download({path,auth=true,label}:{path:string;auth?:boolean;label:string}){
  const {t}=useLocale();const action=useAction();return <><button disabled={action.pending} onClick={()=>void action.run(()=>download(path,auth))}>{action.pending?t("ui.downloading"):label}</button><Alert error={action.error}/></>;}
export function PdfPreview({path}:{path:string}){
  const {t}=useLocale();const [open,setOpen]=useState(false);return <section className="pdf-preview"><button onClick={()=>setOpen(value=>!value)}>{open?t("ui.closePdfPreview"):t("ui.previewPdf")}</button>{open&&<PdfDocument path={path}/>}</section>;}
function PdfDocument({path}:{path:string}){
  const {t}=useLocale();
  const {token}=useAuth();const [media,setMedia]=useState<{path:string;token:string|null;url:string;error:unknown}|null>(null);
  const current=media?.path===path&&media.token===token?media:null;
  useEffect(()=>{const controller=new AbortController();let url='';
    blob(path,true,controller.signal).then(result=>{if(result.blob.type.split(';')[0]!=='application/pdf')throw new ApiError(400,translate("ui.pdfPreviewUnavailable"));if(!controller.signal.aborted){url=URL.createObjectURL(result.blob);setMedia({path,token,url,error:null});}})
      .catch(error=>{if(!controller.signal.aborted)setMedia({path,token,url:'',error});});
    return()=>{controller.abort();if(url)URL.revokeObjectURL(url);};
  },[path,token]);
  return current?.error?<Alert error={current.error}/>:current?.url?<iframe className="pdf-document" title={t("ui.pdfInvitationPreview")} src={current.url} referrerPolicy="no-referrer"/>:<Loading/>;
}
export const formValues=(form:HTMLFormElement)=>Object.fromEntries(new FormData(form).entries()) as Record<string,string>;
export const today=()=>{const date=new Date();return `${date.getFullYear()}-${String(date.getMonth()+1).padStart(2,'0')}-${String(date.getDate()).padStart(2,'0')}`;};
