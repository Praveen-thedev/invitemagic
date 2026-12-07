import {useCallback,useEffect,useRef,useState} from 'react';
import {ApiError} from '../../api/client';
import {studioApi,type Draft,type Payload,type Step} from './studioApi';

export function useStudioDraft(initial:Draft) {
  const [draft,setDraft]=useState(initial);
  const [payload,setPayload]=useState(initial.payload);
  const [state,setState]=useState<'saved'|'dirty'|'saving'|'failure'|'conflict'>('saved');
  const [error,setError]=useState<unknown>(null);
  const latest=useRef({draft:initial,payload:initial.payload});
  const pending=useRef<Promise<void>>(Promise.resolve());
  const failed=useRef(false);
  const conflict=useRef(false);
  const hasUnsaved=useCallback(()=>latest.current.payload!==latest.current.draft.payload,[]);

  function change(next:Payload) {
    latest.current.payload=next;
    setPayload(next);
    if(!conflict.current){failed.current=false;setState('dirty');}
  }

  const accept=useCallback((next:Draft,discardLocal=false)=>{
    latest.current.draft=next;
    if(discardLocal){latest.current.payload=next.payload;setPayload(next.payload);}
    setDraft(next);
    failed.current=false;
    conflict.current=false;
    setError(null);
    setState(latest.current.payload===next.payload?'saved':'dirty');
  },[]);

  const flush=useCallback((step?:Step,manual=false)=>{
    const run=pending.current.then(async()=>{
      const current=latest.current;
      if(current.draft.status!=='DRAFT')return current.draft;
      if(conflict.current || (failed.current&&!manual))throw new ApiError(409,'Draft save requires attention');
      const target=step??current.draft.step;
      if(current.draft.payload===current.payload && current.draft.step===target)return current.draft;
      const snapshot=current.payload;
      setState('saving');
      try {
        const saved=await studioApi.save(current.draft.id,current.draft.revision,target,snapshot);
        current.draft={...saved,payload:snapshot};
        setDraft(saved);
        failed.current=false;
        setError(null);
        setState(current.payload===snapshot?'saved':'dirty');
        return saved;
      } catch(problem) {
        conflict.current=problem instanceof ApiError&&problem.status===409;
        failed.current=true;
        setError(problem);
        setState(conflict.current?'conflict':'failure');
        throw problem;
      }
    });
    pending.current=run.then(()=>{},()=>{});
    return run;
  },[]);

  useEffect(()=>{
    if(state!=='dirty')return;
    const timer=window.setTimeout(()=>void flush().catch(()=>{}),700);
    return ()=>window.clearTimeout(timer);
  },[payload,state,flush]);

  useEffect(()=>{
    const beforeUnload=(event:BeforeUnloadEvent)=>{
      if(hasUnsaved()){event.preventDefault();event.returnValue='';}
    };
    window.addEventListener('beforeunload',beforeUnload);
    return ()=>window.removeEventListener('beforeunload',beforeUnload);
  },[hasUnsaved]);

  async function resolveConflict(reapply:boolean) {
    try {
      const server=await studioApi.get(draft.id);
      accept(server,!reapply||server.status!=='DRAFT');
      if(reapply && server.status==='DRAFT')await flush(undefined,true);
    } catch(problem) {setError(problem);}
  }

  return {draft,payload,state,error,change,flush,accept,resolveConflict,hasUnsaved};
}
