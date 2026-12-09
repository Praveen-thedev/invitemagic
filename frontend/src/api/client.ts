import {appLanguage,translate,type Language} from '../i18n/locale';
import type {Profile,Token,Template,Page,Invitation,Wedding,CreatedInvitation,Share,ShareMetadata,Guest,GuestInput,GuestSummary,Rsvp,RsvpSummary,RsvpSettings,PublicInvitation,PublicGuest,ResponseStatus,MessageLanguage,MessagePreviewRequest,MessagePreview,MessageSaveRequest,SavedMessage,CeremonySchedule,CeremonyWrite,CinematicTemplate,Storyboard,StoryboardOptions,VideoHistory,VideoJob,VideoMusic,VideoSubmit} from '../types/api';
let accessToken: string|null = null;
let expiryHandler: (()=>void)|null = null;
export const session = {set(token:string|null){accessToken=token;},onExpired(handler:(()=>void)|null){expiryHandler=handler;}};
export class ApiError extends Error { constructor(public status:number,message:string){super(message);this.name='ApiError';} }
export function apiUrl(path:string):string {
  const base=import.meta.env.DEV?'':(import.meta.env.VITE_API_BASE_URL || '');
  const origin=base?new URL(base).origin:window.location.origin;
  const url=new URL(path,origin);
  if(url.origin!==origin || !url.pathname.startsWith('/api/v1/')) throw new ApiError(400,translate("ui.theServerReturnedAnInvalidResourceUrl"));
  return base?url.href:url.pathname+url.search;
}
type Options={method?:string;body?:unknown;auth?:boolean;signal?:AbortSignal;headers?:Record<string,string>;language?:Language};
async function response(path:string,options:Options={}):Promise<Response> {
  const headers=new Headers(options.headers);
  const language=options.language??appLanguage();
  const message=(key:Parameters<typeof translate>[0])=>translate(key,{},language);
  headers.set('Accept-Language', language);
  if(options.auth){if(!accessToken)throw new ApiError(401,translate("ui.pleaseSignInToContinue"));headers.set('Authorization',`Bearer ${accessToken}`);}
  const multipart=options.body instanceof FormData;
  const binary=options.body instanceof Blob;
  if(options.body!==undefined&&!multipart)headers.set('Content-Type',binary?'application/octet-stream':'application/json');
  let result:Response;
  try {result=await fetch(apiUrl(path),{method:options.method||'GET',headers,body:options.body===undefined?undefined:multipart||binary?options.body as FormData|Blob:JSON.stringify(options.body),signal:options.signal,credentials:'omit',cache:'no-store',referrerPolicy:'no-referrer'});}
  catch(error){if(error instanceof DOMException&&error.name==='AbortError')throw error;throw new ApiError(0,message("ui.unableToConnectCheckYourConnectionAndTry"));}
  if(!result.ok){
    let detail=message("ui.theRequestCouldNotBeCompleted");
    try {const problem=await result.json() as {detail?:string};if(problem.detail)detail=problem.detail;}catch{/* No response content to show. */}
    if(result.status===401&&options.auth){expiryHandler?.();detail=translate("ui.yourSessionEndedPleaseSignInAgain");}
    if(result.status===403||result.status===404)detail=message("ui.thisItemIsUnavailableOrYouDoNot");
    if(result.status===429)detail=message("ui.tooManyRequestsPleaseWaitAMinuteBefore");
    throw new ApiError(result.status,detail);
  }
  return result;
}
export async function request<T>(path:string,options:Options={}):Promise<T>{const result=await response(path,options);return result.status===204?undefined as T:await result.json() as T;}
export async function blob(path:string,auth:boolean,signal?:AbortSignal):Promise<{blob:Blob;filename:string}>{
  const result=await response(path,{auth,signal});
  const value=await result.blob();
  const filename=/filename="?([^";]+)"?/i.exec(result.headers.get('Content-Disposition')||'')?.[1]?.replace(/[^\p{L}\p{N} ._()-]/gu,'_')||'invitation';
  return {blob:value,filename};
}
export async function download(path:string,auth=true,fallback='invitation'){const result=await blob(path,auth);const url=URL.createObjectURL(result.blob);const a=document.createElement('a');a.href=url;a.download=result.filename==='invitation'?fallback:result.filename;document.body.append(a);a.click();a.remove();window.setTimeout(()=>URL.revokeObjectURL(url),1000);}
export const inv=(id:string|number)=>`/api/v1/invitations/${encodeURIComponent(id)}`;
const q=(values:Record<string,string|number>)=>new URLSearchParams(Object.entries(values).map(([k,v])=>[k,String(v)])).toString();
export const api={
  login:(login:string,password:string)=>request<Token>('/api/v1/auth/login',{method:'POST',body:{login,password}}),
  register:(body:{login:string;displayName:string;phoneNumber:string;password:string})=>request<Profile>('/api/v1/auth/register',{method:'POST',body}),
  me:()=>request<Profile>('/api/v1/me',{auth:true}),
  templates:()=>request<Template[]>('/api/v1/templates'),
  invitations:(page=0)=>request<Page<Invitation>>(`/api/v1/invitations?${q({page,size:10,sort:'id,desc'})}`,{auth:true}),
  invitation:(id:string,signal?:AbortSignal)=>request<Invitation>(inv(id),{auth:true,signal}),
  create:(body:Wedding,key:string)=>request<CreatedInvitation>('/api/v1/invitations',{auth:true,method:'POST',headers:{'Idempotency-Key':key},body}),
  edit:(id:string,body:Partial<Wedding>)=>request<Invitation>(inv(id),{auth:true,method:'PATCH',body}),
  previewInvitationMessage:(id:string,body:MessagePreviewRequest)=>request<MessagePreview>(`${inv(id)}/messages/preview`,{auth:true,method:'POST',body}),
  suggestInvitationHashtags:(id:string,language:MessageLanguage)=>request<{hashtagSuggestions:string[]}>(`${inv(id)}/hashtags/suggestions`,{auth:true,method:'POST',body:{language}}),
  invitationMessage:(id:string,language:MessageLanguage)=>request<SavedMessage>(`${inv(id)}/messages/${encodeURIComponent(language)}`,{auth:true}),
  saveInvitationMessage:(id:string,language:MessageLanguage,body:MessageSaveRequest)=>request<SavedMessage>(`${inv(id)}/messages/${encodeURIComponent(language)}`,{auth:true,method:'PUT',body}),
  ceremonySchedule:(id:string,signal?:AbortSignal)=>request<CeremonySchedule>(`${inv(id)}/ceremonies`,{auth:true,signal}),
  addCeremony:(id:string,body:CeremonyWrite)=>request<CeremonySchedule>(`${inv(id)}/ceremonies`,{auth:true,method:'POST',body}),
  editCeremony:(id:string,ceremony:number,body:CeremonyWrite)=>request<CeremonySchedule>(`${inv(id)}/ceremonies/${ceremony}`,{auth:true,method:'PUT',body}),
  deleteCeremony:(id:string,ceremony:number,scheduleVersion:number,version:number)=>request<CeremonySchedule>(`${inv(id)}/ceremonies/${ceremony}?${q({scheduleVersion,version})}`,{auth:true,method:'DELETE'}),
  reorderCeremonies:(id:string,scheduleVersion:number,ceremonyIds:number[])=>request<CeremonySchedule>(`${inv(id)}/ceremonies/order`,{auth:true,method:'PUT',body:{scheduleVersion,ceremonyIds}}),
  cinematicTemplates:(signal?:AbortSignal)=>request<CinematicTemplate[]>('/api/v1/cinematic/templates',{auth:true,signal}),
  storyboards:(id:string,options:StoryboardOptions,signal:AbortSignal)=>request<Storyboard>(`${inv(id)}/cinematic/storyboard`,{auth:true,method:'POST',body:options,signal}),
  cinematicFrame:async(id:string,key:string,options:StoryboardOptions,snapshotFingerprint:string,signal:AbortSignal)=>{
    const result=await response(`${inv(id)}/cinematic/scenes/${encodeURIComponent(key)}/preview`,{
      auth:true,method:'POST',body:{options,snapshotFingerprint},signal,
    });
    if (result.headers.get('Content-Type')?.split(';')[0]!=='image/png') {
      throw new ApiError(400,translate('ui.previewUnavailable'));
    }
    return result.blob();
  },
  videoHistory:(id:string,page:number,signal:AbortSignal)=>request<VideoHistory>(`${inv(id)}/cinematic/videos?page=${page}`,{auth:true,signal}),
  videoMusic:(signal:AbortSignal)=>request<VideoMusic[]>('/api/v1/cinematic/music',{auth:true,signal}),
  submitVideo:(id:string,body:VideoSubmit,key:string)=>request<VideoJob>(`${inv(id)}/cinematic/videos`,{auth:true,method:'POST',body,headers:{'Idempotency-Key':key}}),
  cancelVideo:(id:string,job:string)=>request<VideoJob>(`${inv(id)}/cinematic/videos/${encodeURIComponent(job)}/cancel`,{auth:true,method:'POST'}),
  videoFile:async(id:string,job:string,save:boolean,length:number,signal:AbortSignal):Promise<Blob>=>{
    if (!Number.isSafeInteger(length) || length<1 || length>104857600) throw new ApiError(400,translate('video.file'));
    const result=await response(`${inv(id)}/cinematic/videos/${encodeURIComponent(job)}/${save?'download':'content'}`,{auth:true,signal});
    if (result.headers.get('Content-Type')?.split(';')[0]!=='video/mp4' || Number(result.headers.get('Content-Length'))!==length) {
      throw new ApiError(400,translate('video.file'));
    }
    const file=await result.blob();
    if (file.size!==length) throw new ApiError(400,translate('video.file'));
    return file;
  },
  shares:(id:string)=>request<ShareMetadata[]>(`${inv(id)}/share-links`,{auth:true}),
  issue:(id:string,expiresAt?:string)=>request<Share>(`${inv(id)}/share-links`,{auth:true,method:'POST',body:expiresAt?{expiresAt}:{}}),
  revoke:(id:string,link:number)=>request<void>(`${inv(id)}/share-links/${link}`,{auth:true,method:'DELETE'}),
  guests:(id:string,page:number,search:string,status:string)=>request<Page<Guest>>(`${inv(id)}/guests?${q({page,size:20,search,status})}`,{auth:true}),
  addGuest:(id:string,body:GuestInput)=>request<Guest>(`${inv(id)}/guests`,{auth:true,method:'POST',body}),
  editGuest:(id:string,guest:Guest,body:GuestInput)=>request<Guest>(`${inv(id)}/guests/${guest.id}`,{auth:true,method:'PATCH',body:{...body,version:guest.version}}),
  deleteGuest:(id:string,guest:number)=>request<void>(`${inv(id)}/guests/${guest}`,{auth:true,method:'DELETE'}),
  guestSummary:(id:string)=>request<GuestSummary>(`${inv(id)}/guests/summary`,{auth:true}),
  importGuests:(id:string,file:File)=>{const body=new FormData();body.append('file',file);return request<{imported:number}>(`${inv(id)}/guests/import`,{auth:true,method:'POST',body});},
  guestLink:(id:string,guest:number,expiresAt?:string)=>request<Share>(`${inv(id)}/guests/${guest}/share-links`,{auth:true,method:'POST',body:expiresAt?{expiresAt}:{}}),
  revokeGuest:(id:string,guest:number,link:number)=>request<void>(`${inv(id)}/guests/${guest}/share-links/${link}/revoke`,{auth:true,method:'POST'}),
  rsvps:(id:string,page:number)=>request<Page<Rsvp>>(`${inv(id)}/rsvps?${q({page,size:20,sort:'createdAt,desc'})}`,{auth:true}),
  rsvpSummary:(id:string)=>request<RsvpSummary>(`${inv(id)}/rsvps/summary`,{auth:true}),
  settings:(id:string,body:RsvpSettings)=>request<RsvpSettings>(`${inv(id)}/rsvp-settings`,{auth:true,method:'PATCH',body}),
  publicInvitation:(token:string)=>request<PublicInvitation>(`/api/v1/public/invitations/${encodeURIComponent(token)}`),
  publicGuest:(token:string)=>request<PublicGuest>(`/api/v1/public/guests/${encodeURIComponent(token)}/invitation`),
  reply:(token:string,body:{response:ResponseStatus;attendeeCount:number},language?:Language)=>request<{id:number}>(`/api/v1/public/guests/${encodeURIComponent(token)}/rsvp`,{method:'POST',body,language}),
  anonymousReply:(token:string,key:string,body:{guestName:string;response:ResponseStatus;attendeeCount:number;message:string})=>request<{id:number}>(`/api/v1/public/shares/${encodeURIComponent(token)}/rsvps`,{method:'POST',headers:{'Idempotency-Key':key},body}),
};
export function frontendShare(share:Share):string{const path=new URL(apiUrl(share.shareUrl),window.location.origin).pathname;const generic=/^\/api\/v1\/public\/invitations\/([A-Za-z0-9_-]{43})$/.exec(path);const guest=/^\/api\/v1\/public\/guests\/([A-Za-z0-9_-]{43})\/invitation$/.exec(path);if(!generic&&!guest)throw new ApiError(400,translate("ui.unrecognizedSharingUrl"));return `${window.location.origin}/${guest?'g':'i'}/${(guest||generic)![1]}`;}
