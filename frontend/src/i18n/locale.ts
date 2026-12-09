import {useSyncExternalStore} from 'react';
import {messages} from './messages';

export type Language = 'en' | 'hi';
export type MessageKey = keyof typeof messages;
type Values = Record<string, string | number>;
const preference = 'invitemagic.app-language';
const listeners = new Set<() => void>();

function readLanguage(): Language {
  try { return localStorage.getItem(preference) === 'hi' ? 'hi' : 'en'; }
  catch { return 'en'; }
}

let current = readLanguage();
export const appLanguage = () => current;

export function setAppLanguage(language: Language) {
  if (current === language) return;
  current = language;
  try {
    if (language === 'en') localStorage.removeItem(preference);
    else localStorage.setItem(preference, language);
  } catch { /* Keep the tab preference. */ }
  updateDocument();
  listeners.forEach(listener => listener());
}

function updateDocument() {
  if (typeof document !== 'undefined') {
    document.documentElement.lang = current;
    document.title = translate('app.title');
  }
}

export function translate(key: MessageKey, values: Values = {}, language: Language = current) {
  return messages[key][language === 'hi' ? 1 : 0].replace(/\{(\w+)\}/g, (token, name: string) =>
    Object.prototype.hasOwnProperty.call(values, name) ? String(values[name]) : token);
}

export function useLocale() {
  const language = useSyncExternalStore(subscribe, appLanguage);
  return {language, t: (key: MessageKey, values?: Values) => translate(key, values, language)};
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => { listeners.delete(listener); };
}

export function templateName(code: string, original: string, language: Language) {
  if (language !== 'hi') return original;
  if (code === 'ROYAL_GOLD') return translate('template.royalGold', {}, language);
  if (code === 'BOTANICAL' && original === translate('template.botanical', {}, 'en')) {
    return translate('template.botanical', {}, language);
  }
  if (code === 'ROYAL_MAROON' && original === translate('template.royalMaroon', {}, 'en')) {
    return translate('template.royalMaroon', {}, language);
  }
  return original;
}

export function previewPath(path: string, language: Language) {
  if (language === 'en') return path;
  return path + (path.includes('?') ? '&' : '?') + 'language=hi';
}

const statusKeys = {
  ALL: 'status.all', PENDING: 'status.pending', ATTENDING: 'status.attending', DECLINED: 'status.declined',
  MAYBE: 'status.maybe', GENERATED: 'status.generated', PROCESSING: 'status.processing',
  FAILED: 'status.failed', CUSTOMER: 'status.customer',
} as const;

export function statusLabel(status: string, language: Language) {
  if (language === 'en' || !Object.prototype.hasOwnProperty.call(statusKeys, status)) return status;
  return translate(statusKeys[status as keyof typeof statusKeys], {}, language);
}

export function categoryName(category: string, language: Language) {
  return language === 'hi' && category.toLowerCase() === 'wedding' ? translate('template.wedding', {}, language) : category;
}

updateDocument();
