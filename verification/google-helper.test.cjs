// Run: CHROME_TEST_EXECUTABLE=/path/to/chrome node verification/google-helper.test.cjs
const {chromium} = require('playwright');
const fs = require('fs');
const path = require('path');
const assert = require('assert/strict');
const crypto = require('crypto');
const helper = fs.readFileSync(path.join(__dirname, '../app/src/main/assets/rich_results_automation.js'), 'utf8');
(async () => {
  const browser = await chromium.launch({headless: true, executablePath: process.env.CHROME_TEST_EXECUTABLE, args:['--no-sandbox']});
  const page = await browser.newPage();
  await page.route('**/*', route => route.fulfill({contentType:'text/html', body:'<html><body></body></html>'}));
  async function setup(markup, address = 'https://search.google.com/test/rich-results/result?id=fixture') {
    await page.goto(address);
    await page.setContent(markup);
    await page.evaluate(helper);
  }
  let passed = 0;
  async function test(name, run) { await run(); passed++; console.log('PASS ' + name); }
  try {
    await test('6 MB CodeMirror model: all Unicode chunks and SHA-256 match', async () => {
      await setup('<div class="CodeMirror" style="width:400px;height:200px"></div>');
      const html='<!doctype html><html><body>'+'Grüße 😀 αβ\n'.repeat(600000)+'</body></html>';
      await page.evaluate(h => {document.querySelector('.CodeMirror').CodeMirror={getValue:()=>h};}, html);
      const prep=await page.evaluate(()=>__hx.prepare(128*1024));
      assert.equal(prep.length, html.length);
      const chunks=await page.evaluate(()=>Array.from({length:__hx.prepared().chunks}, (_,i)=>__hx.chunk(i)));
      assert.equal(chunks.join(''),html);
      await page.waitForFunction(()=>__hx.hash().hash);
      assert.equal(await page.evaluate(()=>__hx.hash().hash),crypto.createHash('sha256').update(html).digest('hex'));
    });
    await test('model-less copy button works without any code candidate or clipboard write',async()=>{
      await setup('<button aria-label="Copy editor content">Copy</button>');
      const html='<!doctype html><html><body>'+'Text 😀'.repeat(100000)+'</body></html>';
      await page.evaluate(h=>{
        window.clipboardCalls=0;
        navigator.clipboard.writeText=()=>{window.clipboardCalls++;return Promise.resolve();};
        document.querySelector('button').onclick=()=>navigator.clipboard.writeText(h);
      },html);
      assert.equal((await page.evaluate(()=>__hx.probeCode())).best,null);
      assert.equal((await page.evaluate(()=>__hx.probeCode())).copyAvailable,true);
      await page.evaluate(()=>__hx.prepare(128*1024));
      await page.waitForFunction(()=>__hx.prepared().ready);
      assert.equal(await page.evaluate(()=>__hx.prepared().length),html.length);
      assert.equal(await page.evaluate(()=>clipboardCalls),0);
    });
    await test('truncated DOM cannot become a successful HTML export',async()=>{
      await setup('<pre></pre>');
      await page.evaluate(()=>document.querySelector('pre').textContent='<!doctype html><html><body>Only visible lines');
      await page.evaluate(()=>__hx.prepare(1024));
      await page.waitForFunction(()=>__hx.prepared().reason==='no-complete-source');
      assert.equal(await page.evaluate(()=>__hx.prepared().ready),false);
    });
    await test('failed second preparation does not reuse stale source',async()=>{
      await setup('<textarea></textarea>');
      await page.evaluate(()=>document.querySelector('textarea').value='<!doctype html><html><body>original</body></html>');
      await page.evaluate(()=>__hx.prepare(1024));
      assert.equal(await page.evaluate(()=>__hx.prepared().ready),true);
      await page.evaluate(()=>{document.body.innerHTML='<pre></pre>';document.querySelector('pre').textContent='<html>incomplete';__hx.prepare(1024);});
      await page.waitForFunction(()=>__hx.prepared().reason==='no-complete-source');
      assert.equal(await page.evaluate(()=>__hx.prepared().ready),false);
      assert.equal(await page.evaluate(()=>__hx.chunk(0)),null);
    });
    await test('URL field and test button are found and receive exactly one click',async()=>{
      await setup('<input type=url aria-label="URL"><button>URL testen</button>');
      await page.evaluate(()=>{window.clicks=0;document.querySelector('button').onclick=()=>clicks++;});
      const result=await page.evaluate(()=>__hx.fillUrl('https://example.com/article'));
      assert.equal(result.ok,true);
      assert.equal((await page.evaluate(()=>__hx.clickTest())).ok,true);
      assert.equal(await page.evaluate(()=>clicks),1);
    });
    await test('refusal dialog on top of the unchanged page is recognised at once',async()=>{
      const dialog=(message)=>`<input type=url aria-label="Enter a URL to test"><button>TEST URL</button><div><div><h2>Something went wrong</h2><div>${message}</div></div><div><button>Dismiss</button></div></div>`;
      const start='https://search.google.com/test/rich-results?hl=en&url=https%3A%2F%2Fexample.com%2F';
      await setup(dialog('Log in and try again'),start);
      const login=await page.evaluate(()=>__hx.status());
      assert.equal(login.phase,'login'); assert.equal(login.error,'Something went wrong Log in and try again');
      await setup(dialog('Try again later'),start);
      assert.equal((await page.evaluate(()=>__hx.status())).phase,'error');
      await setup('<input type=url aria-label="Enter a URL to test"><button>TEST URL</button><div><p>Tip</p><button>Dismiss</button></div>','https://search.google.com/test/rich-results');
      assert.equal((await page.evaluate(()=>__hx.status())).phase,'start');
    });
    console.log(`${passed} tests passed`);
  } finally {await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});
