const {chromium} = require(process.env.PLAYWRIGHT_MODULE || 'playwright');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const root = path.resolve(__dirname, '../..');
const output = path.resolve(process.env.ADVISOR_TEST_OUTPUT || path.join(root, 'backend/target/db-removal-browser'));
fs.mkdirSync(output, {recursive:true});

(async () => {
  const browser = await chromium.launch({channel:'msedge', headless:true});
  try {
    const page = await browser.newPage({viewport:{width:1500,height:1100}});
    const errors = [];
    page.on('pageerror', e => errors.push(e.message));
    const frontend = new URL(process.env.ADVISOR_TEST_FRONTEND_URL || 'http://localhost:5173');
    const backend = new URL(process.env.ADVISOR_TEST_BACKEND_URL || 'http://localhost:18080');
    const apiOrigins = new Set([frontend.origin]);
    if (process.env.ADVISOR_TEST_STATIC_DIR) {
      const fixture = path.resolve(process.env.ADVISOR_TEST_STATIC_DIR);
      const origin = frontend.origin;
      apiOrigins.add('http://localhost:8080');
      // Fulfilled HTML has no server address; allow loopback only in this fixture context.
      await page.context().grantPermissions(['local-network-access'], {origin});
      await page.route(origin + '/', route => route.fulfill({path:path.join(fixture,'index.html')}));
      await page.route(origin + '/assets/*', route => route.fulfill({
        path:path.join(fixture,'assets',path.basename(new URL(route.request().url()).pathname))
      }));
    }
    const externalRequests = [];
    page.on('request', request => {
      if (!['data:', 'blob:'].some(prefix => request.url().startsWith(prefix)) &&
          ![...apiOrigins, backend.origin].includes(new URL(request.url()).origin)) {
        externalRequests.push(request.url());
      }
    });
    for (const origin of apiOrigins) {
      if (origin === backend.origin) continue;
      await page.route(origin + '/api/**', async route => {
        const url = route.request().url().replace(origin, backend.origin);
        await route.continue({url});
      });
    }
    await page.goto(frontend.href);
    await page.locator('.report-tabs button').nth(1).click();
    await page.locator('.history-controls input').setInputFiles(['01_round1.csv','02_round2.csv'].map(f => path.join(root,'test-data/csv-history',f)));
    const historyResponse = page.waitForResponse(r => r.url().endsWith('/csv-preview'));
    await page.locator('.history-controls .csv-confirm').click();
    const response = await historyResponse;
    assert.equal(response.status(),200,await response.text());
    await page.locator('.history-page .report-print-page').first().waitFor({state:'attached'});
    assert.equal(await page.locator('.history-page .report-screen-content .history-student').count(),26);
    await printCheck('.history-page', 6, 'history');
    await page.emulateMedia({media:'screen'});
    await page.locator('.report-tabs button').nth(0).click();
    await page.locator('.score-form input').setInputFiles(path.join(root,'test-data/csv-history/01_round1.csv'));
    await page.locator('.score-form .csv-confirm').click();
    await page.locator('.single-report-panel .report-print-page').first().waitFor({state:'attached'});
    assert.equal(await page.locator('.single-report-panel .report-screen-content .student-ledger').count(),26);
    await printCheck('.single-report-panel',26,'single');
    await page.emulateMedia({media:'screen'});
    const three = 'name,student_id,times,japanese,math,english,deviation_japanese,deviation_math,deviation_english,deviation_three,saitama_deviation_three,first_choice,second_choice,third_choice\nStudent,1,1,50,50,50,50.1,51.2,52.3,55.7,68.2,1,,245\n';
    await page.locator('.score-form input').setInputFiles({name:'three.csv',mimeType:'text/csv',buffer:Buffer.from(three)});
    await page.locator('.score-form .csv-confirm').click();
    await page.waitForFunction(() => document.querySelector('.single-report-panel .ledger-student-head')?.textContent.includes('Student'));
    await printCheck('.single-report-panel',1,'three');
    const heading = await page.locator('.report-print-copy .print-score-summary thead').first().innerText();
    assert(!heading.includes('理科') && !heading.includes('社会') && !heading.includes('5教科'));
    if (!process.env.ADVISOR_TEST_STATIC_DIR) {
      // Average 51.2 and general 55.7 would both give D; Saitama 68.2 gives C for target 72.
      const printed = page.locator('.single-report-panel .report-print-copy');
      assert.match(await printed.locator('.sub-meta-emphasis').first().textContent(), /3教科/);
      assert.equal(await printed.locator('.badge span').first().textContent(), 'C');
      assert.equal(await printed.locator('.print-score-summary tbody tr').last().locator('td').last().textContent(), '68.2');
      const marker = await printed.locator('.axis-marker-student').first().evaluate(el => parseFloat(el.style.left));
      assert(Math.abs(marker - 76.4) < 0.01);
      const codes = [100000, 99999, 1000000, 999999, 11004, 11003, 11002, 11001, 100004, 100003, 100002, 100001];
      const mixed = ids => ({
        name:'mixed.csv', mimeType:'text/csv',
        buffer:Buffer.from(three.split('\n')[0] + '\n' + ids.map(id =>
          three.split('\n')[1].replace('Student,1,', 'Test' + id + ',' + id + ',')).join('\n'))
      });
      await page.emulateMedia({media:'screen'});
      await page.locator('.score-form input').setInputFiles(mixed(codes.slice(0,3)));
      await page.locator('.score-form .csv-confirm').click();
      await page.locator('.single-report-panel .ledger-student-head').first().waitFor();
      for (const area of ['.report-screen-content', '.report-print-copy']) {
        assert.deepEqual(await page.locator(area + ' .result-header-school').allTextContents(),
          ['志成桜塾','花咲スクール','花咲スクール']);
      }
      await printCheck('.single-report-panel',3,'mixed-single');
      await page.emulateMedia({media:'screen'});
      await page.locator('.report-tabs button').nth(1).click();
      await page.locator('.history-controls input').setInputFiles(mixed(codes));
      await page.locator('.history-controls .csv-confirm').click();
      await page.locator('.history-page .report-screen-content .history-student').first().waitFor();
      await printCheck('.history-page',4,'mixed-history');
      assert.equal(await page.locator('.history-page .report-print-copy .history-grade').first().textContent(), 'C');
      const groups = await page.locator('.history-page .report-print-page').evaluateAll(frames => frames.map(frame => {
        const labels = [...frame.querySelectorAll('.history-academy')].filter(el => el.offsetWidth);
        const box = labels[0].getBoundingClientRect();
        const bounds = frame.getBoundingClientRect();
        return [labels.map(el => el.textContent), bounds.right - box.right < 30 && box.top - bounds.top < 10,
          [...frame.querySelectorAll('h2')].map(el => Number(el.textContent.split('ID：')[1]))];
      }));
      assert.deepEqual(groups, [
        [['花咲スクール'],true,[11001,11002,11003,11004,99999]], [['花咲スクール'],true,[1000000]],
        [['志成桜塾'],true,[100000,100001,100002,100003,100004]], [['志成桜塾'],true,[999999]]
      ]);
    }
    assert.deepEqual(errors,[]);
    // Historical fixtures can contain external font links removed from the current app.
    if (!process.env.ADVISOR_TEST_STATIC_DIR) assert.deepEqual(externalRequests,[]);

    async function printCheck(selector, count, name) {
      await page.emulateMedia({media:'print'});
      await page.evaluate(async () => { await document.fonts.ready; window.dispatchEvent(new Event('beforeprint')); await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))); });
      const frames = page.locator(selector + ' .report-print-page');
      assert.equal(await frames.count(),count);
      const sizes = await frames.evaluateAll(items => items.map(frame => {
        const content = frame.querySelector('.report-print-content').getBoundingClientRect();
        const bounds = frame.getBoundingClientRect();
        return {bottom:content.bottom - bounds.bottom,left:bounds.left - content.left,right:content.right - bounds.right,students:frame.querySelectorAll('.history-student,.student-ledger').length};
      }));
      for (const size of sizes) {
        assert(size.bottom <= 1 && size.left <= 1 && size.right <= 1, JSON.stringify(size));
        assert(size.students <= (selector === '.history-page' ? 5 : 1));
      }
      await page.pdf({path:path.join(output,name+'.pdf'),preferCSSPageSize:true,printBackground:true});
      await frames.first().screenshot({path:path.join(output,name+'.png')});
      console.log(name, 'pages=',count,'no overflow');
    }
  } finally { await browser.close(); }
})().catch(error => {console.error(error);process.exitCode=1;});
