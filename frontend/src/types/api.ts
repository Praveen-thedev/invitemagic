import type {Language} from '../i18n/locale';

export interface Profile {id:number;displayName:string;role:string}
export interface Token {accessToken:string;tokenType:string;expiresIn:number}
export interface TemplateFamily {
  cardCode:string;cinematicCode:string;cinematicVersion:number;category:string;art:string;
  names:Record<'en'|'hi',string>;description:Record<'en'|'hi',string>;
}
export interface Template {id:number;templateCode:string;templateName:string;category:string|null;previewUrl:string;family?:TemplateFamily|null}
export interface Page<T> {content:T[];number:number;size:number;totalElements:number;totalPages:number}
export interface Invitation {language?:Language;id:number;eventId:number;templateCode:string;templateName:string;status:string;imageUrl:string|null;pdfUrl:string|null;createdAt:string|null}
export interface Wedding {language?:Language;brideName:string;groomName:string;weddingDate:string;venue:string;city:string;templateCode:string}
export interface CreatedInvitation {invitationId:number;status:'GENERATED'|'PROCESSING';pngUrl:string|null;pdfUrl:string|null}
export interface Share {id:number;shareUrl:string;token:string;expiresAt:string|null}
export interface ShareMetadata {id:number;createdAt:string;expiresAt:string|null;revokedAt:string|null}
export type ResponseStatus='ATTENDING'|'DECLINED'|'MAYBE';
export interface Guest {id:number;guestName:string;email:string|null;phoneNumber:string|null;householdName:string|null;invitedSeats:number;status:string;attendingCount:number;version:number;createdAt:string;updatedAt:string}
export interface GuestInput {guestName:string;email:string;phoneNumber:string;householdName:string;invitedSeats:number}
export interface GuestSummary {totalGuests:number;pendingGuests:number;acceptedGuests:number;declinedGuests:number;maybeGuests:number;invitedSeats:number;confirmedAttendees:number}
export interface RsvpSummary {totalResponses:number;attendingResponses:number;declinedResponses:number;maybeResponses:number;confirmedAttendees:number}
export interface Rsvp {id:number;guestName:string;response:ResponseStatus;attendeeCount:number;message:string|null;createdAt:string;updatedAt:string}
export interface PublicInvitation {brideName:string;groomName:string;weddingDate:string;venue:string;city:string|null;imageUrl:string|null;pdfUrl:string|null}
export interface PublicGuest {salutation:string;invitedSeats:number;invitation:PublicInvitation}
export interface RsvpSettings {enabled:boolean;deadline:string|null;maxPartySize:number}

export type MessageLanguage = 'en' | 'hi' | 'hi-Latn';
export type MessageTone = 'ROMANTIC' | 'ROYAL' | 'TRADITIONAL' | 'SIMPLE';
export interface MessagePreviewRequest {
  language: MessageLanguage;
  tone: MessageTone;
  includeEmojis: boolean;
  story?: string;
  hashtag?: string | null;
}
export interface MessagePreview {
  language: MessageLanguage;
  tone: MessageTone;
  caption: string;
  hashtag: string | null;
  hashtagSuggestions: string[];
}
export interface MessageSaveRequest {
  tone: MessageTone;
  caption: string;
  hashtag: string | null;
  version?: number;
}
export interface SavedMessage extends Omit<MessageSaveRequest,'version'> {
  id: number;
  language: MessageLanguage;
  shareText: string;
  createdAt: string;
  updatedAt: string;
  version: number;
}

export type CeremonyType = 'ENGAGEMENT' | 'MEHENDI' | 'HALDI' | 'TILAK' | 'SANGEET' | 'WEDDING' | 'RECEPTION' | 'CUSTOM';
export interface CeremonyFields {
  ceremonyType: CeremonyType;
  title: string;
  ceremonyDate: string;
  startTime: string | null;
  endTime: string | null;
  venueName: string | null;
  venueAddress: string | null;
  city: string | null;
  mapUrl: string | null;
  dressCode: string | null;
  description: string | null;
  themeCode: string | null;
}
export interface Ceremony extends CeremonyFields {
  id: number;
  displayOrder: number;
  version: number;
  createdAt: string;
  updatedAt: string;
}
export interface CeremonySchedule {
  scheduleVersion: number;
  primary: {date: string; venue: string; city: string | null};
  ceremonies: Ceremony[];
}
export interface CeremonyWrite extends CeremonyFields {
  scheduleVersion: number;
  version?: number;
}

export interface CinematicTemplate {
  templateCode: string;
  templateVersion: number;
  displayNames: Record<Language,string>;
  canvas: {width:number;height:number};
  locales: Language[];
  ceremonySelection: boolean;
  hashtag: boolean;
  customClosing: boolean;
}
export interface StoryboardOptions {
  templateCode: string;
  templateVersion: number;
  locale: Language;
  ceremonyIds?: number[];
  includeHashtag: boolean;
  messageLanguage?: MessageLanguage;
  hashtagOverride?: string;
  closingText?: string;
}
export interface CinematicScene {
  sceneKey: string;
  kind: 'OPENING'|'COUPLE_REVEAL'|'CEREMONY'|'PRIMARY_WEDDING'|'CLOSING';
  title: string;
  startMs: number;
  durationMs: number;
  transitionOut: {type:'CUT'|'CROSSFADE';durationMs:number};
  motion: 'NONE'|'SLOW_ZOOM_IN'|'SLOW_PAN';
}
export interface Storyboard {
  templateCode: string;
  templateVersion: number;
  locale: Language;
  snapshotFingerprint: string;
  canvas: CinematicTemplate['canvas'];
  totalDurationMs: number;
  scenes: CinematicScene[];
  warnings: string[];
}

export type VideoStatus = 'QUEUED'|'RUNNING'|'COMPLETED'|'FAILED'|'CANCELLED';
export type VideoPhase = 'WAITING'|'PREFLIGHT'|'RENDERING'|'ENCODING'|'VERIFYING'|'PUBLISHING'|'DONE';
export type VideoFailure = 'TEMPLATE_VERSION_UNAVAILABLE'|'TEXT_OVERFLOW'|'SNAPSHOT_INVALID'|'RESOURCE_LIMIT'|
  'RENDERER_UNAVAILABLE'|'ENCODER_FAILED'|'INVALID_VIDEO'|'STORAGE_FAILED'|'ATTEMPT_EXPIRED';
export interface VideoJob {
  id:string;
  status:VideoStatus;
  phase:VideoPhase;
  progress:number;
  attempts:number;
  cancelRequested:boolean;
  failureCode:VideoFailure|null;
  failureScene:string|null;
  retryable:boolean;
  createdAt:string;
  updatedAt:string;
  startedAt:string|null;
  finishedAt:string|null;
  video:{byteCount:number;durationMs:number;frameCount:number;width:number;height:number;fps:number;
    videoCodec:string;audioCodec:string|null;sha256:string}|null;
}
export interface VideoHistory {rendererAvailable:boolean;jobs:VideoJob[];hasMore:boolean}
export interface VideoMusic {code:string;name:string;license:string}
export interface VideoSubmit {options:StoryboardOptions;snapshotFingerprint:string;musicCode:string|null}
