import {useLocale} from '../../i18n/locale';
import {useState} from 'react';
import {useQuery,useQueryClient} from '@tanstack/react-query';
import {api,frontendShare} from '../../api/client';
import type {Share} from '../../types/api';
import {Alert,Empty,Input,Notice,Submit,formValues,useAction} from '../../components/UI';
export function IssuedLink({share}:{share:Share}){
  const {t}=useLocale();const action=useAction();return <div className="issued-link"><p className="eyebrow">{t("ui.yourLinkIsReady")}{share.id}</p><p>{t("ui.saveThisLinkNowItCannotBeRetrieved")}</p><input aria-label={t("ui.shareableInvitationLink")} readOnly value={frontendShare(share)} onFocus={e=>e.currentTarget.select()}/><button onClick={()=>void action.run(()=>navigator.clipboard.writeText(frontendShare(share)),()=>action.setMessage(t("ui.linkCopied")))}>{t("ui.copyLink")}</button><Notice>{action.message}</Notice><Alert error={action.error}/><small>{t("ui.anyoneHoldingThisLinkCanAccessTheInvitation")}</small></div>;}
export function Sharing({id}:{id:string}){
  const {language,t}=useLocale();
  const query=useQuery({queryKey:['shares',id],queryFn:()=>api.shares(id)}),client=useQueryClient(),action=useAction();const [share,setShare]=useState<Share|null>(null);
  return <section className="panel sharing"><p className="eyebrow">{t("ui.anOpenInvitation")}</p><h2>{t("ui.shareYourCelebration")}</h2><p>{t("ui.forAPersonalGuestLinkVisitYourGuest")}</p><Alert error={action.error||query.error}/>
    <form onSubmit={e=>{e.preventDefault();const v=formValues(e.currentTarget);if(share&&!window.confirm(t("ui.haveYouSavedThePreviousLinkItWill")))return;void action.run(()=>api.issue(id,v.expiresAt?new Date(v.expiresAt).toISOString():undefined),created=>{setShare(created);void client.invalidateQueries({queryKey:['shares',id]});});}}><Input label={t("ui.linkExpiryOptional")} name="expiresAt" type="datetime-local"/><Submit busy={action.pending}>{t("ui.createShareLink")}</Submit></form>
    {share&&<IssuedLink share={share}/>}<h3>{t("ui.yourGenericLinks")}</h3>{query.data?.length===0&&<Empty>{t("ui.noGenericLinksYet")}</Empty>}
    <ul className="link-list">{query.data?.map(link=><li key={link.id}><div><strong>{t("ui.link")}{link.id}</strong><small>{link.revokedAt?t("ui.revoked"):link.expiresAt?t('share.expires',{date:new Date(link.expiresAt).toLocaleString(language==='hi'?'hi-IN':undefined)}):t("ui.noExpiry")}</small></div><button disabled={action.pending||Boolean(link.revokedAt)} onClick={()=>{if(window.confirm(t('share.revokeConfirm',{id:link.id})))void action.run(()=>api.revoke(id,link.id),()=>{if(share?.id===link.id)setShare(null);void client.invalidateQueries({queryKey:['shares',id]});});}}>{t("ui.revoke")}</button></li>)}</ul>
  </section>;
}
