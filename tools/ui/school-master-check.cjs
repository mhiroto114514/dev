// Run against a freshly built distribution JAR, never a user's live school master.
const {chromium} = require(process.env.PLAYWRIGHT_MODULE || 'playwright');
const {spawn, execFileSync} = require('node:child_process');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const root = path.resolve(__dirname, '../..');
const target = path.join(root, 'backend/target');
const directory = fs.mkdtempSync(path.join(target, 'master-check-'));

(async () => {
  const jar = path.join(target, fs.readdirSync(target).find(n => n.endsWith('.jar')));
  const server = spawn('java', ['-jar', jar, '--server.address=127.0.0.1', '--server.port=0',
    '--spring.config.location=classpath:/application.properties', '--advisor.school-master=classpath:school-master.csv',
    '--advisor.master-directory=' + directory], {windowsHide:true, stdio:['ignore','pipe','inherit']});
  let browser;
  try {
    const port = await new Promise((resolve, reject) => {
      const timeout = setTimeout(() => reject(new Error('Server startup timeout')), 60000);
      let log = '';
      server.stdout.on('data', chunk => {
        log += chunk;
        const match = log.match(/Tomcat started on port (\d+)/);
        if (match) {clearTimeout(timeout); resolve(match[1]);}
      });
      server.on('exit', () => {clearTimeout(timeout); reject(new Error(log));});
      server.on('error', reject);
    });
    const url = 'http://127.0.0.1:' + port;
    const env = {...process.env, ADVISOR_TEST_FRONTEND_URL:url, ADVISOR_TEST_BACKEND_URL:url};
    for (const script of ['tools/db-removal/browser-check.cjs','tools/ui/import-flow-check.cjs',
      'tools/ui/report-parity-check.cjs']) {
      execFileSync(process.execPath, [script], {cwd:root, env, stdio:'inherit', windowsHide:true});
    }
    browser = await chromium.launch({channel:'msedge'});
    const page = await browser.newPage();
    page.setDefaultTimeout(7000);
    await page.goto(url);
    const click = name => page.getByRole('button', {name, exact:true}).click();
    await click('登録高校編集');
    await click('高校を追加');
    await page.locator('dialog input[name=name]').fill('確認校（特進）');
    await page.locator('dialog input[name=deviation]').fill('61.5');
    await page.locator('dialog select').selectOption('PRIVATE');
    await click('保存');
    const row = page.locator('tbody tr').filter({hasText:'確認校'});
    await row.getByText('475').waitFor();
    const notice = page.locator('.school-master [role="status"]');
    assert.equal(await notice.textContent(), '高校番号 475　確認校（特進）を登録しました。');
    await row.getByText('編集').click();
    await page.locator('dialog input[name=name]').fill('確認校（普通）');
    await click('保存');
    await row.getByText('確認校（普通）').waitFor();
    assert.match(await notice.textContent(), /確認校（普通）を更新しました。.*「個別帳票」.*「成績一覧」.*「確認」/);
    const search = page.getByRole('searchbox');
    await search.fill('４７５');
    assert.equal(await page.locator('.school-master tbody tr').count(), 1);
    async function csv() {
      const pending = page.waitForEvent('download');
      await page.getByText('番号対応表をCSV出力', {exact:false}).click();
      const data = fs.readFileSync(await (await pending).path(), 'utf8');
      assert(data.startsWith('\uFEFF高校番号,高校名,区分,基準偏差値'));
      return data;
    }
    const output = await csv();
    assert(output.includes('475,"確認校（普通）",私立,61.5'));
    assert.equal(output.trim().split('\r\n').length, 476);
    page.on('dialog', dialog => dialog.accept());
    await row.getByText('使用停止').click();
    await row.waitFor({state:'hidden'});
    assert.equal(await notice.textContent(), '高校番号 475　確認校（普通）を使用停止にしました。');
    assert(!(await csv()).includes('確認校'));
    const sample = 'name,student_id,times,japanese,math,english,deviation_japanese,deviation_math,deviation_english,deviation_three,saitama_deviation_three,first_choice,second_choice,third_choice\nStudent,1,1,50,50,50,50,50,50,55,61.5,475,,\n';
    for (const api of ['csv-import','csv-preview']) {
      const response = await page.request.post(url + '/api/judgements/' + api, {multipart:{
        [api === 'csv-import' ? 'file' : 'files']:{name:'test.csv',mimeType:'text/csv',buffer:Buffer.from(sample)}
      }});
      assert.equal((await response.json()).ledgers[0].results[0].targetDeviationValue, 61.5);
    }
    await page.getByLabel('表示対象').selectOption('inactive');
    await row.getByText('使用再開').click();
    await row.waitFor({state:'hidden'});
    assert.equal(await notice.textContent(), '高校番号 475　確認校（普通）の使用を再開しました。');
    assert((await csv()).includes('確認校'));
    await page.setViewportSize({width:390,height:844});
    assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
    console.log('PASS: add, edit, search, export, disable, judge, restore, mobile');
  } finally {
    server.kill();
    await browser?.close();
  }
})().catch(error => { console.error(error); process.exitCode = 1; });
