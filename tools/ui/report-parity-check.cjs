// Use the isolated, unmodified school master launched by school-master-check.cjs.
const {chromium} = require(process.env.PLAYWRIGHT_MODULE || 'playwright');
const assert = require('node:assert/strict');

const csv = `name,student_id,times,japanese,math,english,science,socialstudies,deviation_japanese,deviation_math,deviation_english,deviation_science,deviation_socialstudies,deviation_three,deviation_five,saitama_deviation_three,saitama_deviation_five,first_choice,second_choice,third_choice,fourth_choice,fifth_choice
乙,123456,7,11,22,33,44,55,31.1,42.2,53.3,64.4,75.5,50,51,76.5,66,21,1,5,2,4
甲,11001,1,81,72,63,,,61.1,52.2,43.3,,,50,,68.2,,1,2,4,5,21`;

const students = [
  {code:'11001', name:'甲', academy:'花咲スクール', round:1,
    scores:['81','72','63'], totals:['216'], deviations:['61.1','52.2','43.3'], combined:['68.2'],
    schools:['大宮（理数）','浦和（普通）','浦和第一女子（普通）','市立浦和（普通）','市立大宮北（普通）'],
    grades:'CCBBA'},
  {code:'123456', name:'乙', academy:'志成桜塾', round:7,
    scores:['11','22','33','44','55'], totals:['66','165'], deviations:['31.1','42.2','53.3','64.4','75.5'],
    combined:['76.5','66.0'], schools:['市立大宮北（普通）','大宮（理数）','市立浦和（普通）','浦和（普通）','浦和第一女子（普通）'],
    grades:'ADBCC'}
];

async function load(page, form, endpoint) {
  await page.locator(form + ' input[type=file]').setInputFiles({
    name:'parity.csv', mimeType:'text/csv', buffer:Buffer.from(csv)
  });
  const pending = page.waitForResponse(r => r.url().endsWith(endpoint));
  await page.locator(form + ' .csv-confirm').click();
  const response = await pending;
  assert.equal(response.status(), 200, await response.text());
  return (await response.json()).ledgers.sort((a,b) => Number(a.studentCode) - Number(b.studentCode));
}

async function individual(report, s) {
  assert.deepEqual(await report.locator('.ledger-student-head span').allTextContents(),
    ['生徒コード: ' + s.code, '氏名: ' + s.name]);
  assert.equal(await report.locator('.result-header-school').textContent(), s.academy);
  assert.equal(await report.locator('.result-header h2').textContent(), '第' + s.round + '回 学力診断テスト');
  const rows = report.locator('.print-score-summary tbody tr');
  assert.deepEqual(await rows.nth(0).locator('td').allTextContents(), [...s.scores, ...s.totals]);
  assert.deepEqual(await rows.nth(1).locator('td').allTextContents(), [...s.deviations, ...s.combined]);
  const blocks = report.locator('.school-result-block');
  assert.deepEqual(await blocks.locator('h3').allTextContents(), s.schools);
  assert.deepEqual(await blocks.locator('.badge span').allTextContents(), [...s.grades]);
  assert.deepEqual(await blocks.locator('.meta').allTextContents(), s.schools.map((_, i) => '第' + (i+1) + '志望 ／ 公立'));
  const markers = await blocks.locator('.axis-marker-student').evaluateAll(nodes => nodes.map(n => parseFloat(n.style.left)));
  assert.equal(markers.length, 5);
  for (const left of markers) assert.ok(Math.abs(left - (Number(s.combined.at(-1)) - 30) * 2) < 0.001);
}

async function history(report, s) {
  assert.equal(await report.locator('h2').textContent(), '氏名：' + s.name + '　 ID：' + s.code);
  assert.equal(await report.locator('.history-academy').textContent(), s.academy);
  const row = report.locator('tbody tr').nth(s.round - 1);
  const pad = (values, length) => values.concat(Array(length - values.length).fill('—'));
  assert.deepEqual(await row.locator('td').allTextContents(), [
    ...pad(s.scores, 5), ...pad(s.deviations, 5), ...pad(s.combined, 2),
    ...s.schools.flatMap((school, i) => [school, s.grades[i]])
  ]);
}

(async () => {
  const browser = await chromium.launch({channel:'msedge'});
  try {
    const page = await browser.newPage();
    page.setDefaultTimeout(7000);
    await page.goto(process.env.ADVISOR_TEST_FRONTEND_URL);
    const ledgers = await load(page, '.score-form', '/csv-import');
    for (const [selector, check] of [['.student-ledger', individual], ['.history-student', history]]) {
      if (check === history) {
        await page.locator('.report-tabs button').nth(1).click();
        assert.deepEqual(await load(page, '.history-controls', '/csv-preview'), ledgers);
      }
      for (const [media, area] of [['screen','.report-screen-content'], ['print','.report-print-copy']]) {
        await page.emulateMedia({media});
        const reports = page.locator(area + ' ' + selector);
        await reports.first().waitFor();
        assert.equal(await reports.count(), students.length);
        for (const s of students) await check(reports.filter({hasText:s.code}), s);
      }
      await page.emulateMedia({media:'screen'});
    }
    console.log('Report parity passed: individual/history, screen/print');
  } finally {
    await browser.close();
  }
})().catch(error => {console.error(error); process.exitCode = 1;});
