import type {Reporter,TestCase,TestResult,FullResult} from '@playwright/test/reporter';
const redact=(text:string)=>text.replace(/(\/(?:i|g)\/|\/api\/v1\/public\/(?:guests|shares|invitations)\/|#guest=)[A-Za-z0-9_-]+/g,'$1[redacted]').replace(/Bearer\s+[A-Za-z0-9_.-]+/g,'Bearer [redacted]');
export default class SafeReporter implements Reporter {
  onTestEnd(test:TestCase,result:TestResult){process.stdout.write(`${result.status}: ${test.title}\n`);for(const error of result.errors)process.stdout.write(redact(error.message||'Browser test failed')+'\n');}
  onEnd(result:FullResult){process.stdout.write(`Browser result: ${result.status}\n`);}
}
