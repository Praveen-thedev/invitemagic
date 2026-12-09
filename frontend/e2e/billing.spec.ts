import {expect,test,type Page} from '@playwright/test';
import {createHmac,randomUUID} from 'node:crypto';

test.skip(process.env.E2E_BILLING_FAKE!=='true','Requires the guarded disposable fake billing fixture');

async function login(page:Page,credentials:{login:string;password:string}) {
  await page.getByLabel('Email address').fill(credentials.login);
  await page.getByLabel('Password',{exact:true}).fill(credentials.password);
  await page.getByRole('button',{name:'Sign in',exact:true}).click();
}

test('fake checkout resumes a pending order and generates the paid card',async({page,request},info)=>{
  test.setTimeout(95000);
  const credentials={login:randomUUID()+'@example.test',password:randomUUID()+'Aa9!'};
  expect((await request.post('/api/v1/auth/register',{data:{...credentials,displayName:'Synthetic billing fixture',
    phoneNumber:'65'+Date.now()}})).status()).toBe(201);
  const {accessToken}=await (await request.post('/api/v1/auth/login',{data:credentials})).json();
  const headers={Authorization:'Bearer '+accessToken};
  const draft=await (await request.post('/api/v1/studio/drafts',{headers})).json();
  const root='/api/v1/studio/drafts/'+draft.id;
  expect((await request.put(root,{headers,data:{revision:0,step:'review',payload:{
    ...draft.payload,format:'CARD',cardTemplate:'ROYAL_GOLD',bride:'Asha',groom:'Dev',date:'2099-02-15',venue:'Palace',
  }}})).status()).toBe(200);

  await page.route('https://checkout.razorpay.com/v1/checkout.js', route=>route.fulfill({contentType:'application/javascript',body:`
    window.Razorpay=class {
      constructor(options){this.options=options;}
      open(){
        const panel=document.createElement('section');
        panel.setAttribute('role','dialog');
        panel.textContent='Synthetic payment simulator';
        const close=document.createElement('button');
        close.textContent='Dismiss simulated checkout';
        close.onclick=()=>{panel.remove();this.options.modal.ondismiss();};
        const authorize=document.createElement('button');
        authorize.textContent='Simulate authorized payment';
        authorize.onclick=async()=>{
          const order=this.options.order_id;
          const payment='pay_'+order.substring(6)+'A';
          const bytes=new TextEncoder();
          const key=await crypto.subtle.importKey('raw',bytes.encode('synthetic-callback-secret'),{name:'HMAC',hash:'SHA-256'},false,['sign']);
          const signed=await crypto.subtle.sign('HMAC',key,bytes.encode(order+'|'+payment));
          const signature=Array.from(new Uint8Array(signed),b=>b.toString(16).padStart(2,'0')).join('');
          panel.remove();
          this.options.handler({razorpay_order_id:order,razorpay_payment_id:payment,razorpay_signature:signature});
        };
        panel.append(close,authorize);
        document.body.prepend(panel);
      }
    };
  `}));
  await page.goto('/invitations/studio/'+draft.id+'/review');
  await login(page,credentials);
  await page.getByRole('button',{name:'Prepare private preview'}).click();
  await expect(page.getByRole('button',{name:'Generate invitation',exact:true})).toBeDisabled();
  await expect(page.getByRole('heading',{name:'Choose a package'})).toBeVisible();
  await page.getByRole('region',{name:'Choose a package'}).screenshot({path:info.outputPath('synthetic-pricing-en.png')});
  await page.setViewportSize({width:390,height:860});
  await page.getByLabel('App language').selectOption('hi');
  await expect(page.getByRole('heading',{name:'पैकेज चुनें'})).toBeVisible();
  await page.getByRole('region',{name:'पैकेज चुनें'}).screenshot({path:info.outputPath('synthetic-pricing-hi.png')});
  await page.getByLabel('ऐप की भाषा').selectOption('en');
  await page.getByRole('button',{name:'Select Essential'}).click();
  await page.getByRole('button',{name:/Confirm .* test order/}).click();
  await expect(page).toHaveURL(/\/orders\/[0-9a-f-]{36}$/);
  const local=page.url().split('/').at(-1)!;
  const order=await (await request.get('/api/v1/orders/'+local,{headers})).json();
  const provider=order.checkout.providerOrder as string;
  await page.getByRole('button',{name:'Open test checkout'}).click();
  await page.getByRole('button',{name:'Dismiss simulated checkout'}).click();
  await expect(page.getByText(/Checkout closed/)).toBeVisible();
  await page.getByRole('button',{name:'Open test checkout'}).click();
  await page.getByRole('button',{name:'Simulate authorized payment'}).click();
  await expect(page.getByText('Awaiting confirmation',{exact:true})).toBeVisible();
  await page.getByRole('button',{name:'Refresh status'}).click();
  await expect(page.getByText('Awaiting confirmation',{exact:true})).toBeVisible();

  const payment='pay_'+provider.substring(6);
  const event=JSON.stringify({event:'payment.captured',payload:{payment:{entity:{id:payment,order_id:provider}}}});
  const hmac=createHmac('sha256','synthetic-webhook-secret').update(event).digest('hex');
  expect((await request.post('/api/v1/webhooks/razorpay',{headers:{'Content-Type':'application/json',
    'X-Razorpay-Event-Id':'evt_'+randomUUID(),'X-Razorpay-Signature':hmac},data:event})).status()).toBe(204);
  await expect(page.getByText('Payment verified',{exact:true})).toBeVisible({timeout:15000});
  await expect(page.getByText('Checking payment with Razorpay.',{exact:true})).toHaveCount(0);
  await page.screenshot({path:info.outputPath('synthetic-paid-order.png'),fullPage:true});
  await page.getByRole('link',{name:'Continue in Invitation Studio'}).click();
  await page.getByRole('button',{name:'Prepare private preview'}).click();
  const generated=page.waitForResponse(response=>response.url().endsWith('/finalize')&&response.request().method()==='POST');
  page.once('dialog',dialog=>dialog.accept());
  await page.getByRole('button',{name:'Generate invitation',exact:true}).click();
  const result=await generated;
  expect(result.status()).toBe(202);
  const {invitationId}=await result.json();
  const pdf=await request.get('/api/v1/invitations/'+invitationId+'/pdf',{headers});
  expect(pdf.status()).toBe(200);
  expect(pdf.headers()['content-type']).toContain('application/pdf');
  const history=await (await request.get('/api/v1/orders',{headers})).json();
  expect(history.orders).toHaveLength(1);
  expect(history.orders[0].fulfillment).toBe('SUBMITTED');
});
