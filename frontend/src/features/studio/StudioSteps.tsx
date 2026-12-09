import {useQuery} from '@tanstack/react-query';
import {api} from '../../api/client';
import {Alert,Field,Image,Input,Loading,today} from '../../components/UI';
import {previewPath,useLocale} from '../../i18n/locale';
import {ceremonyTypes} from '../ceremonies/CeremonySchedule';
import {messageTones} from '../messaging/InvitationMessaging';
import type {MessageTone} from '../../types/api';
import {studioApi,type DraftEvent,type Payload} from './studioApi';
import {designName,FamilyMeta,FamilyThumbnail,useFamilyFilter} from '../templates/FamilyCatalog';
import {capabilityFor} from './DesignPersonalization';

export type StudioFields={value:Payload;onChange:(next:Payload)=>void};
const nullable=(value:string)=>value||null;

export function DesignStep({value,onChange}:StudioFields){
  const {language,t}=useLocale();
  const capabilities=useQuery({queryKey:['studio-capabilities'],queryFn:({signal})=>studioApi.capabilities(signal)});
  const cards=useQuery({queryKey:['templates'],queryFn:api.templates});
  const movies=useQuery({queryKey:['cinematic-templates'],queryFn:({signal})=>api.cinematicTemplates(signal),enabled:value.format==='BOTH'});
  const filtered=useFamilyFilter(cards.data??[]);
  const selected=cards.data?.find(item=>item.templateCode===value.cardTemplate);
  function setDesign(next:Payload){
    if(value.personalization&&(next.cardTemplate!==value.cardTemplate||!capabilityFor(capabilities.data?.personalization,next))){
      if(window.confirm(t('personal.confirmDesign')))onChange({...next,personalization:null});
    } else onChange(next);
  }
  const chooseCard=(code:string)=>{
    const family=cards.data?.find(card=>card.templateCode===code)?.family;
    setDesign({...value,cardTemplate:nullable(code),...(family?{
      videoTemplate:family.cinematicCode,videoVersion:family.cinematicVersion,
    }:{})});
  };
  return <>
  <div className="studio-layout">
    <div>
      <fieldset className="studio-formats"><legend>{t('studio.output')}</legend>
        {(['CARD','BOTH','VIDEO'] as const).map(format=><label key={format}>
          <input type="radio" name="format" checked={value.format===format} disabled={format==='VIDEO'}
            onChange={()=>setDesign({...value,format})}/>
          <span><strong>{t(`studio.${format}`)}</strong><small>{t(`studio.${format}Help`)}</small></span>
        </label>)}
      </fieldset>
      <Alert error={cards.error||movies.error||capabilities.error}/>
      {(cards.isPending||capabilities.isPending)&&<Loading/>}
      {value.format==='BOTH'&&capabilities.data&&!capabilities.data.rendererAvailable&&<p className="notice">{t('studio.videoUnavailable')}</p>}
      <Field label={t('invitation.create.design')}>
        <select required value={value.cardTemplate??''} onChange={e=>chooseCard(e.target.value)}>
          <option value="" disabled>{t('ui.chooseADesign')}</option>
          {cards.data?.map(card=><option key={card.id} value={card.templateCode}>{designName(card,language)}</option>)}
        </select>
      </Field>
      {value.format==='BOTH'&&<Field label={t('cinematic.template')}>
        <select required value={value.videoTemplate?value.videoTemplate+'/'+value.videoVersion:''} onChange={e=>{
          const match=movies.data?.find(item=>item.templateCode+'/'+item.templateVersion===e.target.value);
          if(match)setDesign({...value,videoTemplate:match.templateCode,videoVersion:match.templateVersion});
        }}>
          <option value="" disabled>{t('ui.chooseADesign')}</option>
          {movies.data?.map(movie=><option key={movie.templateCode+'/'+movie.templateVersion}
            value={movie.templateCode+'/'+movie.templateVersion}>{movie.displayNames[language]} · v{movie.templateVersion}</option>)}
        </select>
      </Field>}
    </div>
    {selected&&<aside className="studio-card-sample"><Image path={previewPath(selected.previewUrl,value.cardLanguage)}
      alt={designName(selected,language)}/></aside>}
  </div>
  {cards.data&&<section className="studio-family-picker" aria-label={t('collection.browse')}>
    {filtered.controls}
    {!filtered.visible.length&&<p role="status">{t('collection.empty')}</p>}
    <div className="studio-family-grid">
      {filtered.visible.map(design=><button type="button" key={design.id} aria-pressed={value.cardTemplate===design.templateCode}
        onClick={()=>chooseCard(design.templateCode)}>
        <FamilyThumbnail design={design}/>
        <strong>{designName(design,language)}</strong>
        <FamilyMeta design={design} rendererAvailable={capabilities.data?.rendererAvailable}/>
        {design.family&&<small>{design.family.description[language]}</small>}
      </button>)}
    </div>
  </section>}
  </>;
}

export function CoupleStep({value,onChange}:StudioFields){
  const {t}=useLocale();
  return <>
    <div className="form-grid">
      <Input label={t('invitation.create.bride')} required maxLength={150} value={value.bride??''}
        onChange={e=>onChange({...value,bride:nullable(e.target.value)})}/>
      <Input label={t('invitation.create.groom')} required maxLength={150} value={value.groom??''}
        onChange={e=>onChange({...value,groom:nullable(e.target.value)})}/>
    </div>
    <Input label={t('invitation.create.weddingDate')} required type="date" min={today()} value={value.date??''}
      onChange={e=>onChange({...value,date:nullable(e.target.value)})}/>
    <Input label={t('invitation.create.venue')} required maxLength={300} value={value.venue??''}
      onChange={e=>onChange({...value,venue:nullable(e.target.value)})}/>
    <Input label={t('invitation.create.city')} maxLength={100} value={value.city??''}
      onChange={e=>onChange({...value,city:nullable(e.target.value)})}/>
  </>;
}

export function EventsStep({value,onChange}:StudioFields){
  const {t}=useLocale();
  function set(events:DraftEvent[]){onChange({...value,events});}
  function edit(id:string,update:Partial<DraftEvent>){set(value.events.map(event=>event.id===id?{...event,...update}:event));}
  function move(index:number,target:number){
    const reordered=[...value.events];
    const [event]=reordered.splice(index,1);
    reordered.splice(target,0,event);
    set(reordered);
  }
  return <>
    <p>{t('studio.eventsHelp')}</p>
    {value.events.map((event,index)=><fieldset className="studio-event" key={event.id}>
      <legend>{t('studio.eventNumber',{number:index+1})}</legend>
      <div className="form-grid">
        <Field label={t('ceremony.type')}><select value={event.type} onChange={e=>edit(event.id,{type:e.target.value as DraftEvent['type']})}>
          {ceremonyTypes.map(type=><option key={type} value={type}>{t(`ceremony.${type}`)}</option>)}
        </select></Field>
        <Input label={t('ceremony.title')} required maxLength={150} value={event.title??''}
          onChange={e=>edit(event.id,{title:nullable(e.target.value)})}/>
        <Input label={t('ceremony.date')} required type="date" value={event.date??''}
          onChange={e=>edit(event.id,{date:nullable(e.target.value)})}/>
        <Input label={t('ceremony.venue')} maxLength={255} value={event.venue??''}
          onChange={e=>edit(event.id,{venue:nullable(e.target.value)})}/>
        <Input label={t('ceremony.start')} type="time" value={event.start??''}
          onChange={e=>edit(event.id,{start:nullable(e.target.value)})}/>
        <Input label={t('ceremony.end')} type="time" value={event.end??''}
          onChange={e=>edit(event.id,{end:nullable(e.target.value)})}/>
        <Input label={t('ceremony.city')} maxLength={150} value={event.city??''}
          onChange={e=>edit(event.id,{city:nullable(e.target.value)})}/>
      </div>
      <div className="actions">
        <button type="button" disabled={index===0} onClick={()=>move(index,index-1)}>{t('studio.moveUp')}</button>
        <button type="button" disabled={index===value.events.length-1} onClick={()=>move(index,index+1)}>{t('studio.moveDown')}</button>
        <button type="button" onClick={()=>set(value.events.filter(item=>item.id!==event.id))}>{t('studio.remove')}</button>
      </div>
    </fieldset>)}
    <button type="button" disabled={value.events.length>=30} onClick={()=>set([...value.events,{
      id:crypto.randomUUID(),type:'HALDI',title:null,date:value.date,start:null,end:null,venue:null,city:null,
    }])}>{t('ceremony.add')}</button>
  </>;
}

const languageOptions=<><option value="en" lang="en">English</option><option value="hi" lang="hi">हिन्दी</option></>;
export function PersonalizeStep({value,onChange}:StudioFields){
  const {t}=useLocale();
  const music=useQuery({queryKey:['video-music'],queryFn:({signal})=>api.videoMusic(signal),enabled:value.format==='BOTH'});
  return <>
    <div className="form-grid">
      <Field label={t('invitation.create.cardLanguage')}><select value={value.cardLanguage}
        onChange={e=>onChange({...value,cardLanguage:e.target.value as Payload['cardLanguage']})}>{languageOptions}</select></Field>
      <Field label={t('messaging.language')}><select value={value.captionLanguage}
        onChange={e=>onChange({...value,captionLanguage:e.target.value as Payload['captionLanguage']})}>
        {languageOptions}<option value="hi-Latn">Hinglish</option>
      </select></Field>
      <Field label={t('messaging.tone')}><select value={value.tone} onChange={e=>onChange({...value,tone:e.target.value as MessageTone})}>
        {Object.entries(messageTones).map(([tone,label])=><option key={tone} value={tone}>{t(label)}</option>)}
      </select></Field>
      {value.format==='BOTH'&&<Field label={t('cinematic.language')}><select value={value.sceneLanguage}
        onChange={e=>onChange({...value,sceneLanguage:e.target.value as Payload['sceneLanguage']})}>{languageOptions}</select></Field>}
    </div>
    <Field label={t('studio.customCaption')}><textarea rows={4} maxLength={3000} value={value.caption??''}
      onChange={e=>onChange({...value,caption:nullable(e.target.value)})}/></Field>
    <Input label={t('messaging.hashtag')} maxLength={81} value={value.hashtag??''}
      onChange={e=>onChange({...value,hashtag:nullable(e.target.value)})}/>
    {value.format==='BOTH'&&<>
      <label className="cinematic-toggle"><input type="checkbox" checked={value.includeHashtag}
        onChange={e=>onChange({...value,includeHashtag:e.target.checked})}/>{t('cinematic.hashtag')}</label>
      <Input label={t('cinematic.closing')} maxLength={150} value={value.closing??''}
        onChange={e=>onChange({...value,closing:nullable(e.target.value)})}/>
      <Field label={t('video.music')}><select value={value.music??''} onChange={e=>onChange({...value,music:nullable(e.target.value)})}>
        <option value="">{t('video.silent')}</option>
        {music.data?.map(track=><option key={track.code} value={track.code}>{track.name} · {track.license}</option>)}
      </select></Field>
      <Alert error={music.error}/>
    </>}
  </>;
}
