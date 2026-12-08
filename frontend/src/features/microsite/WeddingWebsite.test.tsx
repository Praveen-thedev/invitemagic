import {act,render,screen} from '@testing-library/react';
import {afterEach,expect,it,vi} from 'vitest';
import {WeddingWebsite} from './WeddingWebsite';
import type {WebsiteContent} from './micrositeApi';

const content:WebsiteContent={theme:'FLORAL_ROMANCE',themeVersion:1,locale:'en',bride:'Anaya',groom:'Kabir',
  date:'2099-02-15',countdown:null,countdownZone:null,venue:null,schedule:[],story:null,closing:null,hashtag:null,
  card:false,video:false,rsvp:false};
const media={image:null,pdf:null,video:null};

afterEach(()=>{vi.useRealTimers();});

it('renders literal owner text and keeps unapproved sections and media absent',()=>{
  const {container}=render(<WeddingWebsite content={{...content,story:'<script>alert(1)</script>'}} media={media}/>);
  expect(screen.getByText('<script>alert(1)</script>')).toBeInTheDocument();
  expect(container.querySelector('script, video, img')).toBeNull();
  expect(screen.queryByRole('heading',{name:'Wedding schedule'})).toBeNull();
  expect(screen.queryByText('Until we celebrate')).toBeNull();
});

it('uses the published Hindi locale and completes the countdown without adding a fictional time',()=>{
  vi.useFakeTimers();vi.setSystemTime(new Date('2099-02-15T11:59:59Z'));
  const {unmount}=render(<WeddingWebsite content={{...content,locale:'hi',countdown:'2099-02-15T12:00:00Z',
    countdownZone:'Asia/Kolkata'}} media={media}/>);
  expect(screen.getByText('समारोह तक')).toBeInTheDocument();
  act(()=>vi.advanceTimersByTime(1000));
  expect(screen.getByText('समारोह का समय आ गया है')).toBeInTheDocument();
  expect(screen.queryByText('समारोह तक')).toBeNull();
  unmount();
  expect(vi.getTimerCount()).toBe(0);
});
