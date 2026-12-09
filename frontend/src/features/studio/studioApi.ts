import {request} from '../../api/client';
import type {Language} from '../../i18n/locale';
import type {CeremonyType,MessageLanguage,MessageTone,Storyboard} from '../../types/api';

export const steps=['design','couple','events','personalize','review'] as const;
export type Step=typeof steps[number];
export type DraftEvent={id:string;type:CeremonyType;title:string|null;date:string|null;start:string|null;
  end:string|null;venue:string|null;city:string|null};
export type Payload={
  format:'CARD'|'VIDEO'|'BOTH';cardTemplate:string|null;videoTemplate:string|null;videoVersion:number|null;
  bride:string|null;groom:string|null;date:string|null;venue:string|null;city:string|null;
  cardLanguage:Language;sceneLanguage:Language;events:DraftEvent[];
  captionLanguage:MessageLanguage;tone:MessageTone;caption:string|null;hashtag:string|null;
  includeHashtag:boolean;closing:string|null;music:string|null;
  personalization?:Personalization|null;
};
export type Crop={x:number;y:number;zoom:number};
export type Personalization={version:1;palette:string;font:string;monogram:'DEFAULT'|'HIDE'|'AUTO'|'CUSTOM';initials:string|null;
  firstFamily:string|null;secondFamily:string|null;photo:string|null;crop:Crop|null};
export type DesignCapability={version:1;card:string;video:string;videoVersion:number;photo:boolean;aspect:string|null;
  fonts:string[];palettes:{id:string;swatches:string[]}[]};
export type CouplePhoto={id:string;width:number;height:number};
export type Draft={id:string;revision:number;step:Step;status:'DRAFT'|'SUBMITTING'|'SUBMITTED';payload:Payload;
  fingerprint:string|null;invitationId:number|null;videoJobId:string|null;updatedAt:string};
type Summary=Pick<Draft,'id'|'step'|'status'|'invitationId'|'updatedAt'>&{format:Payload['format']};
export type Reviewed={revision:number;fingerprint:string;caption:string;hashtags:string[];storyboard:Storyboard|null;rendererAvailable:boolean};
const base='/api/v1/studio/drafts';
const path=(id:string)=>base+'/'+encodeURIComponent(id);
export const studioPath=(id:string,step:Step|'generation')=>'/invitations/studio/'+encodeURIComponent(id)+'/'+step;

export const studioApi={
  list:(page:number,signal:AbortSignal)=>request<{drafts:Summary[];hasMore:boolean}>(base+'?page='+page,{auth:true,signal}),
  capabilities:(signal:AbortSignal)=>request<{formats:Payload['format'][];rendererAvailable:boolean;personalization?:DesignCapability[]}>(base+'/capabilities',{auth:true,signal}),
  create:()=>request<Draft>(base,{auth:true,method:'POST'}),
  get:(id:string,signal?:AbortSignal)=>request<Draft>(path(id),{auth:true,signal}),
  operation:(id:string,signal:AbortSignal)=>request<Draft>(path(id)+'/operation',{auth:true,signal}),
  save:(id:string,revision:number,step:Step,payload:Payload)=>request<Draft>(path(id),{
    auth:true,method:'PUT',body:{revision,step,payload},
  }),
  discard:(id:string,revision:number)=>request<void>(path(id)+'?revision='+revision,{auth:true,method:'DELETE'}),
  review:(id:string,revision:number,signal:AbortSignal)=>request<Reviewed>(path(id)+'/preview',{auth:true,method:'POST',body:{revision},signal}),
  caption:(id:string,revision:number,signal:AbortSignal)=>request<Pick<Reviewed,'caption'|'hashtags'>>(path(id)+'/preview/caption',{
    auth:true,method:'POST',body:{revision},signal,
  }),
  image:(id:string,fingerprint:string,scene?:string)=>path(id)+'/preview/'+
    (scene?'scenes/'+encodeURIComponent(scene):'card')+'?fingerprint='+encodeURIComponent(fingerprint),
  finalize:(id:string,revision:number,fingerprint:string)=>request<Draft>(path(id)+'/finalize',{
    auth:true,method:'POST',headers:{'Idempotency-Key':id},body:{revision,fingerprint},
  }),
  resume:(id:string)=>request<Draft>(path(id)+'/operation',{auth:true,method:'POST'}),
  photos:(id:string,signal:AbortSignal)=>request<CouplePhoto[]>(path(id)+'/photos',{auth:true,signal}),
  uploadPhoto:(id:string,key:string,file:File)=>request<CouplePhoto>(path(id)+'/photos',{
    auth:true,method:'POST',headers:{'Idempotency-Key':key,'X-Photo-Consent':'true'},body:file,
  }),
  photo:(id:string,photo:string)=>path(id)+'/photos/'+encodeURIComponent(photo),
  removePhoto:(id:string,photo:string)=>request<void>(path(id)+'/photos/'+encodeURIComponent(photo),{auth:true,method:'DELETE'}),
};
