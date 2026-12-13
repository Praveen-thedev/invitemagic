import {expect,test} from '@playwright/test';

test('SPA, checkout, guest and wedding documents apply their security policies',async({page,request})=>{
  for(const path of ['/','/index.html','/invitations/1/cinematic','/checkout/synthetic']) {
    const response=await request.get(path);
    expect(response.status()).toBe(200);
    const headers=response.headers();
    expect(headers['content-security-policy']).toContain("default-src 'none'");
    expect(headers['content-security-policy']).toContain("object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'");
    expect(headers['content-security-policy']).toContain('https://checkout.razorpay.com');
    expect(headers['content-security-policy']).toContain("media-src 'self' blob:");
    expect(headers['content-security-policy']).toContain('frame-src blob:');
    expect(headers['content-security-policy']).not.toMatch(/unsafe-inline|unsafe-eval/);
    expect(headers['referrer-policy']).toBe('no-referrer');
    expect(headers['x-content-type-options']).toBe('nosniff');
    expect(headers['permissions-policy']).toContain('geolocation=()');
    expect(headers['strict-transport-security']).toBeUndefined();
    expect((await response.headersArray()).filter(header=>header.name.toLowerCase()==='content-security-policy')).toHaveLength(1);
  }
  for(const path of ['/i/synthetic','/g/synthetic','/w/unpublished-security-fixture']) {
    const response=await request.get(path);
    expect(response.status()).toBe(path.startsWith('/w/')?404:200);
    const headers=response.headers();
    expect(headers['content-security-policy']).toContain("script-src 'self';");
    expect(headers['content-security-policy']).not.toContain('razorpay.com');
    expect(headers['x-robots-tag']).toBe('noindex, nofollow');
    expect(headers['referrer-policy']).toBe('no-referrer');
  }

  await page.goto('/g/synthetic');
  await expect(page.getByRole('heading',{name:'This invitation is unavailable'})).toBeVisible();
  const [loaded]=await Promise.all([
    page.waitForNavigation(),
    page.getByRole('link',{name:'Sign in',exact:true}).click(),
  ]);
  expect(loaded?.headers()['content-security-policy']).toContain('https://checkout.razorpay.com');
  await expect(page.getByRole('button',{name:'Sign in',exact:true})).toBeVisible();
  const directive=await page.evaluate(()=>new Promise<string>(resolve=>{
    window.addEventListener('securitypolicyviolation',event=>resolve(event.effectiveDirective),{once:true});
    const fixture=document.createElement('script');
    fixture.textContent='window.syntheticCspFixtureRan = true';
    document.head.appendChild(fixture);
  }));
  expect(directive).toBe('script-src-elem');
});
