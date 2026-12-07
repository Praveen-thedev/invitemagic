import {act,renderHook} from '@testing-library/react';
import {afterEach,expect,it,vi} from 'vitest';
import {ApiError} from '../../api/client';
import {studioApi,type Draft} from './studioApi';
import {useStudioDraft} from './useStudioDraft';

const fixture:Draft={id:'101d39ad-03f8-4f2e-b10d-dc62c093b729',revision:0,step:'couple',status:'DRAFT',
  fingerprint:null,invitationId:null,videoJobId:null,updatedAt:new Date().toISOString(),payload:{
    format:'CARD',cardTemplate:'ROYAL_GOLD',videoTemplate:null,videoVersion:null,
    bride:null,groom:null,date:null,venue:null,city:null,events:[],cardLanguage:'en',sceneLanguage:'hi',
    captionLanguage:'hi-Latn',tone:'SIMPLE',caption:null,hashtag:null,includeHashtag:false,closing:null,music:null,
  }};

afterEach(()=>vi.restoreAllMocks());

it('serializes saves and keeps edits made while a previous revision is in flight',async()=>{
  let resolve!: (value:Draft)=>void;
  const save=vi.spyOn(studioApi,'save').mockImplementationOnce(()=>new Promise(done=>{resolve=done;}))
    .mockImplementation(async (_id,revision,step,payload)=>({...fixture,revision:revision+1,step,payload}));
  const {result}=renderHook(()=>useStudioDraft(fixture));
  const first={...fixture.payload,bride:'अनाया'};
  const second={...first,groom:'Kabir'};
  let writing!:Promise<Draft>;
  await act(async()=>{result.current.change(first);writing=result.current.flush('couple');await Promise.resolve();});
  expect(save).toHaveBeenCalledTimes(1);
  await act(async()=>{
    result.current.change(second);
    const queued=result.current.flush('events');
    resolve({...fixture,revision:1,payload:first});
    await writing;
    await queued;
  });
  expect(save).toHaveBeenLastCalledWith(fixture.id,1,'events',second);
  expect(result.current.payload).toEqual(second);
  expect(result.current.state).toBe('saved');
});

it('retains local edits on a revision conflict and reapplies only by explicit action',async()=>{
  const save=vi.spyOn(studioApi,'save').mockRejectedValueOnce(new ApiError(409,'Conflict'))
    .mockImplementation(async (_id,revision,step,payload)=>({...fixture,revision:revision+1,step,payload}));
  vi.spyOn(studioApi,'get').mockResolvedValue({...fixture,revision:4,payload:{...fixture.payload,bride:'Other tab'}});
  const {result}=renderHook(()=>useStudioDraft(fixture));
  const mine={...fixture.payload,bride:'My edit'};
  await act(async()=>{
    result.current.change(mine);
    await expect(result.current.flush()).rejects.toMatchObject({status:409});
  });
  expect(result.current.state).toBe('conflict');
  expect(result.current.payload).toEqual(mine);
  expect(save).toHaveBeenCalledTimes(1);
  await act(async()=>result.current.resolveConflict(true));
  expect(save).toHaveBeenLastCalledWith(fixture.id,4,'couple',mine);
  expect(result.current.state).toBe('saved');
});
