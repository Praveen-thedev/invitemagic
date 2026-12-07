import {useState} from 'react';
import {useQuery,useQueryClient} from '@tanstack/react-query';
import {api,ApiError} from '../../api/client';
import {Alert,Field,Input,Loading,Notice,Submit,useAction} from '../../components/UI';
import {translate,useLocale,type MessageKey} from '../../i18n/locale';
import type {MessageLanguage,MessageTone,SavedMessage} from '../../types/api';

const languages: MessageLanguage[] = ['en','hi','hi-Latn'];
export const messageTones: Record<MessageTone,MessageKey> = {
  ROMANTIC:'messaging.romantic', ROYAL:'messaging.royal',
  TRADITIONAL:'messaging.traditional', SIMPLE:'messaging.simple',
};

type Draft = {
  tone: MessageTone;
  caption: string;
  hashtag: string;
  version?: number;
  story: string;
  includeEmojis: boolean;
  suggestions: string[];
};

function fromSaved(saved: SavedMessage | null | undefined): Draft {
  return {
    tone: saved?.tone ?? 'ROMANTIC', caption: saved?.caption ?? '', hashtag: saved?.hashtag ?? '',
    version: saved?.version, story: '', includeEmojis: false, suggestions: [],
  };
}

export function whatsappUrl(text: string) {
  return 'https://wa.me/?text=' + encodeURIComponent(text);
}

export function InvitationMessaging({id,cardLanguage='en'}:{id:string;cardLanguage?:'en'|'hi'}) {
  const {t}=useLocale();
  const queryClient=useQueryClient();
  const [language,setLanguage]=useState<MessageLanguage>(cardLanguage);
  const [drafts,setDrafts]=useState<Partial<Record<MessageLanguage,Draft>>>({});
  const [savedNotice,setSavedNotice]=useState(false);
  const [copied,setCopied]=useState(false);
  const action=useAction();
  const queryKey=['invitation-message',id,language];
  const query=useQuery({
    queryKey,
    queryFn:async()=>{
      try { return await api.invitationMessage(id,language); }
      catch(error) { if(error instanceof ApiError&&error.status===404)return null; throw error; }
    },
  });

  const draft=drafts[language]??fromSaved(query.data);
  const change=(patch:Partial<Draft>)=>{
    setSavedNotice(false);
    setCopied(false);
    setDrafts(current=>({...current,[language]:{...(current[language]??draft),...patch}}));
  };
  const forgetDraft=()=>setDrafts(current=>({...current,[language]:undefined}));
  const selectLanguage=(value:MessageLanguage)=>{
    setLanguage(value);
    setSavedNotice(false);
    setCopied(false);
    action.clearError();
  };

  const ready=!query.isPending&&!query.isError;
  const saved=query.data;
  return <section className="panel invitation-messaging" aria-labelledby="message-heading">
    <h2 id="message-heading">{t('messaging.title')}</h2>
    <Field label={t('messaging.language')}>
      <select aria-label={t('messaging.language')} value={language} disabled={action.pending}
        onChange={event=>selectLanguage(event.target.value as MessageLanguage)}>
        {languages.map(code=><option key={code} value={code} lang={code}>
          {{en:'English',hi:'हिन्दी','hi-Latn':'Hinglish'}[code]}
        </option>)}
      </select>
    </Field>
    {query.isPending&&<Loading/>}
    <Alert error={query.error||action.error}/>
    {query.isError&&<button type="button" onClick={()=>void query.refetch()}>{t('messaging.retryLoad')}</button>}
    {ready&&<>
      <form onSubmit={event=>{
        event.preventDefault();
        setSavedNotice(false);
        setCopied(false);
        void action.run(async()=>{
          const result=await api.saveInvitationMessage(id,language,{
            tone:draft.tone,caption:draft.caption,hashtag:draft.hashtag.trim()?draft.hashtag:null,version:draft.version,
          });
          queryClient.setQueryData(queryKey,result);
          forgetDraft();
          setSavedNotice(true);
        });
      }}>
        <fieldset disabled={action.pending}>
          <Field label={t('messaging.tone')}>
            <select aria-label={t('messaging.tone')} value={draft.tone}
              onChange={event=>change({tone:event.target.value as MessageTone})}>
              {(Object.keys(messageTones) as MessageTone[]).map(tone=><option key={tone} value={tone}>{t(messageTones[tone])}</option>)}
            </select>
          </Field>
          <Field label={t('messaging.story')}>
            <textarea aria-label={t('messaging.story')} rows={2} value={draft.story} aria-describedby="message-story-limit" lang={language}
              onChange={event=>change({story:event.target.value})}/>
          </Field>
          <p className="muted" id="message-story-limit">{t('messaging.storyLimit')}</p>
          <label><input type="checkbox" checked={draft.includeEmojis}
            onChange={event=>change({includeEmojis:event.target.checked})}/> {t('messaging.emojis')}</label>
          <div className="actions">
            <button type="button" onClick={()=>void action.run(async()=>{
              const result=await api.previewInvitationMessage(id,{
                language,tone:draft.tone,story:draft.story,includeEmojis:draft.includeEmojis,
                hashtag:draft.hashtag.trim()?draft.hashtag:null,
              });
              change({caption:result.caption,suggestions:result.hashtagSuggestions});
            })}>{t('messaging.preview')}</button>
            <button type="button" onClick={()=>void action.run(async()=>{
              const result=await api.suggestInvitationHashtags(id,language);
              change({suggestions:result.hashtagSuggestions});
            })}>{t('messaging.suggest')}</button>
          </div>
          <Field label={t('messaging.caption')}>
            <textarea aria-label={t('messaging.caption')} rows={6} required lang={language} value={draft.caption}
              onChange={event=>change({caption:event.target.value})}/>
          </Field>
          <Input label={t('messaging.hashtag')} value={draft.hashtag}
            onChange={event=>change({hashtag:event.target.value})}/>
          {draft.suggestions.length>0&&<>
            <p className="muted">{t('messaging.suggestionsHelp')}</p>
            <div className="actions">
              {draft.suggestions.map(tag=><button type="button" key={tag} aria-pressed={draft.hashtag===tag}
                onClick={()=>change({hashtag:tag})}>{tag}</button>)}
            </div>
          </>}
        </fieldset>
        <Submit busy={action.pending}>{t('messaging.save')}</Submit>
        {action.error instanceof ApiError&&action.error.status===409&&<button type="button" disabled={action.pending}
          onClick={()=>void action.run(async()=>{
            await query.refetch({throwOnError:true});
            forgetDraft();
          })}>{t('messaging.reload')}</button>}
      </form>
      <Notice>{savedNotice?t('messaging.saved'):copied?t('messaging.copied'):null}</Notice>
      {saved&&<div className="saved-invitation-message">
        <Field label={t('messaging.savedText')}>
          <textarea aria-label={t('messaging.savedText')} rows={4} readOnly lang={language} value={saved.shareText}
            onFocus={event=>event.currentTarget.select()}/>
        </Field>
        <div className="actions">
          <button type="button" disabled={action.pending} onClick={()=>void action.run(async()=>{
            if(!navigator.clipboard)throw new Error(translate('messaging.clipboardUnavailable'));
            try { await navigator.clipboard.writeText(saved.shareText); }
            catch { throw new Error(translate('messaging.clipboardUnavailable')); }
            setCopied(true);
            setSavedNotice(false);
          })}>{t('messaging.copy')}</button>
          <a className="text-link" href={whatsappUrl(saved.shareText)} target="_blank"
            rel="noopener noreferrer">{t('messaging.whatsapp')}</a>
        </div>
        <p className="muted">{t('messaging.attachment')}</p>
      </div>}
    </>}
  </section>;
}
