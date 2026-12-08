import {useEffect,useId,useState,type ReactNode} from 'react';
import {useQuery} from '@tanstack/react-query';
import {useLocation,useParams} from 'react-router-dom';
import {api,apiUrl,blob} from '../../api/client';
import {Download,Image,Loading} from '../../components/UI';
import {appLanguage,translate,useLocale,type Language,type MessageKey} from '../../i18n/locale';
import {RsvpForm} from '../sharing/PublicInvitation';
import {websiteApi,type Theme,type WebsiteContent,type WebsiteMedia} from './micrositeApi';
import './website.css';

export const themeNames:Record<Theme,MessageKey> = {
  ROYAL_PALACE:'website.royal', FLORAL_ROMANCE:'website.floral', DIVINE_HERITAGE:'website.divine',
  BLACK_GOLD:'website.black', MODERN_ELEGANCE:'website.modern',
};

const ornaments:Record<Theme,string> = {
  ROYAL_PALACE:'✦', FLORAL_ROMANCE:'❧', DIVINE_HERITAGE:'✺', BLACK_GOLD:'◆', MODERN_ELEGANCE:'✳',
};

export function weddingDate(date:string,locale:Language) {
  return new Intl.DateTimeFormat(locale,{dateStyle:'long',timeZone:'UTC'}).format(new Date(`${date}T12:00:00Z`));
}

function CeremonyTime({value,locale}:{value:string;locale:Language}) {
  const text = new Intl.DateTimeFormat(locale,{hour:'numeric',minute:'2-digit',timeZone:'UTC'});
  return <time dateTime={value}>{text.format(new Date(`2000-01-01T${value.slice(0,5)}:00Z`))}</time>;
}

function initials(names:(string|null)[],locale:Language) {
  const segmenter = new Intl.Segmenter(locale,{granularity:'grapheme'});
  return names.filter((name):name is string=>Boolean(name)).map(name=>[...segmenter.segment(name.trim())][0]?.segment??'').join(' & ');
}

function Countdown({target,locale}:{target:string;locale:Language}) {
  const [now,setNow]=useState(Date.now);
  useEffect(()=>{const timer=window.setInterval(()=>setNow(Date.now()),1000);return ()=>window.clearInterval(timer);},[]);
  const t=(key:MessageKey)=>translate(key,{},locale);
  const left=Date.parse(target)-now;
  if(left<=0)return <p className="wedding-count-complete">{t('website.completed')}</p>;
  const minutes=Math.floor(left/60000), hours=Math.floor(minutes/60);
  const units=[['website.days',Math.floor(hours/24)],['website.hours',hours%24],['website.minutes',minutes%60]] as const;
  return <div className="wedding-count"><p>{t('website.countdown')}</p><dl>{units.map(([key,value])=>
    <div key={key}><dt>{t(key)}</dt><dd>{new Intl.NumberFormat(locale).format(value)}</dd></div>)}</dl></div>;
}

function Location({value,locale}:{value:NonNullable<WebsiteContent['venue']>;locale:Language}) {
  if(!value.name&&!value.address&&!value.city&&!value.mapUrl)return null;
  return <div className="wedding-location">
    {value.name&&<strong>{value.name}</strong>}
    {(value.address||value.city)&&<p>{[value.address,value.city].filter(Boolean).join(', ')}</p>}
    {value.mapUrl&&<a href={value.mapUrl} target="_blank" rel="noopener noreferrer">{translate('website.directions',{},locale)} ↗</a>}
  </div>;
}

function PrivateMovie({path,locale}:{path:string;locale:Language}) {
  const [attempt,setAttempt]=useState(0);
  const [result,setResult]=useState<{attempt:number;src:string|null}|null>(null);
  const current=result?.attempt===attempt?result:null;
  useEffect(()=>{
    if(!attempt)return;
    const controller=new AbortController();let url:string|undefined;
    void blob(path,true,controller.signal).then(({blob:file})=>{
      if(controller.signal.aborted)return;
      if(file.type.split(';')[0]!=='video/mp4'){setResult({attempt,src:null});return;}
      url=URL.createObjectURL(file);setResult({attempt,src:url});
    }).catch(()=>{if(!controller.signal.aborted)setResult({attempt,src:null});});
    return ()=>{controller.abort();if(url)URL.revokeObjectURL(url);};
  },[attempt,path]);
  const loading=attempt>0&&!current;
  if(current?.src)return <Movie src={current.src} locale={locale}/>;
  return <>{current&&<p role="status">{translate('website.mediaUnavailable',{},locale)}</p>}
    <button type="button" disabled={loading} onClick={()=>setAttempt(attempt+1)}>
      {translate(loading?'ui.pleaseWait':'website.loadVideo',{},locale)}
    </button></>;
}

function Movie({src,poster,locale}:{src:string;poster?:string;locale:Language}) {
  const [failed,setFailed]=useState(false);
  const label=translate('website.watch',{},locale);
  return failed?<p role="status">{translate('website.mediaUnavailable',{},locale)}</p>:
    <video aria-label={label} src={src} poster={poster} controls playsInline preload="none" onError={()=>setFailed(true)}/>;
}

function PublicCard({path,locale}:{path:string;locale:Language}) {
  const [failed,setFailed]=useState(false);
  return failed?<p role="status">{translate('website.mediaUnavailable',{},locale)}</p>:
    <img loading="lazy" width={1080} height={1350} src={apiUrl(path)}
      alt={translate('website.card',{},locale)} onError={()=>setFailed(true)}/>;
}

export function WeddingWebsite({content,media,preview=false,rsvp}:{content:WebsiteContent;media:WebsiteMedia;preview?:boolean;rsvp?:ReactNode}) {
  const {locale,theme}=content;
  const t=(key:MessageKey)=>translate(key,{},locale);
  const monogram=initials([content.bride,content.groom],locale);
  return <article lang={locale} className={`wedding-page wedding-${theme.toLowerCase()}`}>
    <header className="wedding-hero">
      <div className="wedding-hero-frame">
        <span className="wedding-crest" aria-hidden="true">{ornaments[theme]}</span>
        {monogram&&<p className="wedding-monogram" aria-hidden="true">{monogram}</p>}
        <p className="wedding-eyebrow">{t('website.celebration')}</p>
        <h1>{content.bride&&content.groom?<>{content.bride}<i>{t('share.and')}</i>{content.groom}</>:t('website.celebration')}</h1>
        {content.date&&<time dateTime={content.date} className="wedding-date">{weddingDate(content.date,locale)}</time>}
        {content.venue&&<Location value={content.venue} locale={locale}/>}
      </div>
    </header>
    {content.countdown&&<Countdown target={content.countdown} locale={locale}/>}
    <div className="wedding-body">
      {content.story&&<section className="wedding-story"><h2>{t('website.story')}</h2><p>{content.story}</p></section>}
      {!!content.schedule.length&&<section className="wedding-schedule"><h2>{t('website.schedule')}</h2>
        <ol>{content.schedule.map((event,index)=><li key={`${event.date}/${index}`}>
          <time dateTime={event.date}>{weddingDate(event.date,locale)}</time>
          <h3>{event.title}</h3>
          {event.start&&<p><CeremonyTime value={event.start} locale={locale}/>{event.end&&<> – <CeremonyTime value={event.end} locale={locale}/></>}</p>}
          {event.venue&&<Location value={event.venue} locale={locale}/>}
        </li>)}</ol>
      </section>}
      {(media.video||media.image)&&<div className="wedding-media-grid">
        {media.video&&<section><h2>{t('website.watch')}</h2>{preview?<PrivateMovie key={media.video} path={media.video} locale={locale}/>:
          <Movie key={media.video} src={apiUrl(media.video)} poster={media.image?apiUrl(media.image):undefined} locale={locale}/>}</section>}
        {media.image&&<section><h2>{t('website.card')}</h2>{preview?<Image path={media.image} auth alt={t('website.card')}/>:
          <PublicCard key={media.image} path={media.image} locale={locale}/>}
          <div className="wedding-downloads">
            {preview?<><Download path={media.image} label={t('ui.savePng')}/>{media.pdf&&<Download path={media.pdf} label={t('ui.savePdf')}/>}</>:
              <><a href={apiUrl(media.image)} download="wedding-invitation.png">{t('ui.savePng')}</a>
                {media.pdf&&<a href={apiUrl(media.pdf)} download="wedding-invitation.pdf">{t('ui.savePdf')}</a>}</>}
          </div></section>}
      </div>}
      {rsvp}
    </div>
    <footer className="wedding-closing">
      {content.closing&&<p>{content.closing}</p>}
      {content.hashtag&&<strong>{content.hashtag}</strong>}
      <small>{t('website.hostedBy')}</small>
    </footer>
  </article>;
}

function WeddingRsvp({slug,token,locale}:{slug:string;token:string|null;locale:Language}) {
  const requestKey=useId();
  const {data,isError,isPending}=useQuery({queryKey:['wedding-guest',slug,requestKey],enabled:!!token,gcTime:0,staleTime:0,
    queryFn:({signal})=>websiteApi.eligibleGuest(slug,token!,locale,signal)});
  if(!isError&&data&&token)return <RsvpForm key={token} token={token} seats={data.seats} personal locale={locale}
    submitPersonal={async reply=>{await websiteApi.eligibleGuest(slug,token,locale);return api.reply(token,reply,locale);}}/>;
  if(token&&isPending)return <Loading/>;
  return <p className="wedding-rsvp-note">{translate(isError?'website.guestUnavailable':'website.guestLinkNeeded',{},locale)}</p>;
}

export function PublicWeddingWebsite() {
  const {slug=''}=useParams();
  const {hash}=useLocation();
  const {t}=useLocale();
  const token=new URLSearchParams(hash.slice(1)).get('guest');
  const guestToken=token&&/^[A-Za-z0-9_-]{43}$/.test(token)?token:null;
  const query=useQuery({queryKey:['public-wedding',slug],queryFn:({signal})=>websiteApi.published(slug,signal),
    gcTime:0,staleTime:0,refetchOnWindowFocus:true,refetchOnReconnect:true});
  const locale=query.data?.content.locale;
  useEffect(()=>{
    document.title='InviteMagic · '+translate('website.celebration',{},locale);
    if(locale)document.documentElement.lang=locale;
    return ()=>{document.title=translate('app.title');document.documentElement.lang=appLanguage();};
  },[locale]);
  if(query.isPending)return <main><Loading/></main>;
  if(query.isError)return <main className="narrow"><h1>{t('website.unavailable')}</h1>
    <p>{t('website.unavailableHelp')}</p><button type="button" onClick={()=>void query.refetch()}>{t('website.retry')}</button></main>;
  const {content,revision}=query.data;
  const media={image:content.card?websiteApi.asset(slug,revision,'png'):null,pdf:content.card?websiteApi.asset(slug,revision,'pdf'):null,
    video:content.video?websiteApi.asset(slug,revision,'video'):null};
  return <main className="wedding-guest"><WeddingWebsite content={content} media={media}
    rsvp={content.rsvp?<WeddingRsvp key={guestToken} slug={slug} token={guestToken} locale={content.locale}/>:null}/></main>;
}
