import {inv,request} from '../../api/client';
import type {Language} from '../../i18n/locale';

export const themes = ['ROYAL_PALACE','FLORAL_ROMANCE','DIVINE_HERITAGE','BLACK_GOLD','MODERN_ELEGANCE'] as const;
export const websiteUnsavedKey = 'wedding-website-unsaved';
export type Theme = typeof themes[number];

export interface WebsiteDraft {
  slug:string; theme:Theme; locale:Language; names:boolean; date:boolean; venue:boolean; mapUrl:string|null;
  ceremonies:number[]; ceremonyVenues:boolean; ceremonyDirections:boolean; story:string|null; closing:string|null;
  hashtag:string|null; countdownTime:string|null; countdownZone:string|null; card:boolean; videoJob:string|null; rsvp:boolean;
}

export interface WebsiteState {
  version:number; draft:WebsiteDraft|null; suggestedSlug:string; slugLocked:boolean; publicUrl:string|null;
  publishedAt:string|null; liveRsvp:boolean; cardReady:boolean;
}

interface Venue {name:string|null; address:string|null; city:string|null; mapUrl:string|null}
interface Ceremony {title:string; date:string; start:string|null; end:string|null; venue:Venue|null}
export interface WebsiteContent {
  theme:Theme; themeVersion:number; locale:Language; bride:string|null; groom:string|null; date:string|null;
  countdown:string|null; countdownZone:string|null; venue:Venue|null; schedule:Ceremony[]; story:string|null;
  closing:string|null; hashtag:string|null; card:boolean; video:boolean; rsvp:boolean;
}

export interface WebsitePreview {
  content:WebsiteContent; fingerprint:string; privateImage:string|null; privatePdf:string|null; privateVideo:string|null;
}

export interface WebsiteMedia {image:string|null; pdf:string|null; video:string|null}

const owner = (id:string)=>`${inv(id)}/microsite`;
const publicPath = (slug:string)=>`/api/v1/public/weddings/${encodeURIComponent(slug)}`;

export const websiteApi = {
  state:(id:string,signal?:AbortSignal)=>request<WebsiteState>(owner(id),{auth:true,signal}),
  save:(id:string,version:number,draft:WebsiteDraft)=>request<WebsiteState>(owner(id),{auth:true,method:'PUT',body:{version,draft}}),
  preview:(id:string)=>request<WebsitePreview>(`${owner(id)}/preview`,{auth:true,method:'POST'}),
  publish:(id:string,version:number,fingerprint:string,key:string)=>request(`${owner(id)}/publish`,{
    auth:true,method:'POST',body:{version,fingerprint},headers:{'Idempotency-Key':key},
  }),
  revoke:(id:string,version:number)=>request<WebsiteState>(`${owner(id)}/unpublish`,{auth:true,method:'POST',body:{version}}),
  published:(slug:string,signal:AbortSignal)=>request<{content:WebsiteContent;revision:string}>(publicPath(slug),{signal}),
  eligibleGuest:(slug:string,token:string,locale:Language,signal?:AbortSignal)=>request<{seats:number}>(`${publicPath(slug)}/guest`,{
    signal,language:locale,headers:{'X-Wedding-Guest':token},
  }),
  asset:(slug:string,revision:string,kind:'png'|'pdf'|'video')=>`${publicPath(slug)}/assets/${kind}?revision=${encodeURIComponent(revision)}`,
};
