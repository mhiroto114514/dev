import {useEffect, useRef, useState} from 'react';
import './school-master.css';

const endpoint = '/api/school-master';

async function request(path = '', options = {}) {
  const response = await fetch(endpoint + path, {cache: 'no-store', ...options});
  const data = await response.json();
  if (!response.ok) throw new Error(data.message || '高校情報を処理できませんでした。');
  return data;
}

function download(schools, categories) {
  const lines = ['高校番号,高校名,区分,基準偏差値'];
  for (const school of schools) {
    if (!school.active) continue;
    // Quoting alone does not prevent spreadsheet formula evaluation.
    const name = school.name.replace(/^(?=\s*[=+@\-＝＋＠－])/, "'").replaceAll('"', '""');
    lines.push([school.id, '"' + name + '"', categories[school.category], school.deviation.toFixed(1)].join(','));
  }
  const link = document.createElement('a');
  link.href = URL.createObjectURL(new Blob(['\uFEFF', lines.join('\r\n') + '\r\n'], {type: 'text/csv;charset=utf-8'}));
  link.download = '高校番号対応表_' + new Date().toLocaleDateString('sv-SE').replaceAll('-', '') + '.csv';
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 1000);
}

function Editor({school, categories, busy, error, close, save}) {
  const dialog = useRef(null);
  useEffect(() => {
    const element = dialog.current;
    element.showModal();
    return () => element.close();
  }, []);

  function submit(event) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    save({...school, name: form.get('name'), category: form.get('category'), deviation: Number(form.get('deviation'))});
  }

  return <dialog ref={dialog} aria-labelledby="editor-title" onCancel={event => {
    event.preventDefault();
    if (!busy) close();
  }}>
    <form onSubmit={submit}>
      <h2 id="editor-title" className="csv-import-heading">{school.id ? '登録高校の編集' : '高校の追加'}</h2>
      <div className="school-field">高校番号<span>{school.id ? school.id + '　（変更不可）' : '保存時に自動採番'}</span></div>
      <label className="school-field">高校名（学科・コース）
        <input name="name" required maxLength={120} defaultValue={school.name} placeholder="例：大宮（理数）"/>
      </label>
      <label className="school-field">区分
        <select name="category" defaultValue={school.category}>{categories}</select>
      </label>
      <label className="school-field">基準偏差値
        <input name="deviation" type="number" min="0" max="100" step="0.1" required defaultValue={school.deviation}/>
      </label>
      <small>保存した内容は次回の判定から反映されます。</small>
      {error && <p role="alert">{error}</p>}
      <div className="school-actions">
        <button type="button" className="csv-file-button" disabled={busy} onClick={close}>キャンセル</button>
        <button className="csv-action" disabled={busy}>保存</button>
      </div>
    </form>
  </dialog>;
}

export default function SchoolMaster({categories}) {
  const [master, setMaster] = useState(null);
  const [query, setQuery] = useState('');
  const [category, setCategory] = useState('');
  const [status, setStatus] = useState('active');
  const [editing, setEditing] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');

  useEffect(() => {
    const controller = new AbortController();
    request('', {signal: controller.signal}).then(setMaster).catch(e => {
      if (!controller.signal.aborted) setError(e.message);
    });
    return () => controller.abort();
  }, []);

  function clear() {
    setQuery('');
    setCategory('');
    setStatus('active');
  }

  async function save(school, statusChange = false) {
    if (busy) return;
    setBusy(true);
    setError('');
    setMessage('');
    const {id, ...values} = school;
    try {
      const updated = await request(id ? '/' + id : '', {
        method: id ? 'PUT' : 'POST', headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({...values, revision: master.revision})
      });
      setMaster(updated);
      setEditing(null);
      if (!id) clear();
      const saved = id ? updated.schools.find(s => s.id === id) : updated.schools.at(-1);
      const label = '高校番号 ' + saved.id + '　' + saved.name;
      if (statusChange) {
        setMessage(label + (saved.active ? 'の使用を再開しました。' : 'を使用停止にしました。'));
      } else if (!id) {
        setMessage(label + 'を登録しました。');
      } else {
        setMessage(label + 'を更新しました。表示中の帳票に反映するには、「個別帳票」または「成績一覧」タブで、もう一度「確認」を押してください。');
      }
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  }

  const options = Object.entries(categories).map(([key, label]) => <option key={key} value={key}>{label}</option>);
  const term = query.trim().normalize('NFKC').toLowerCase();
  const rows = master?.schools.filter(s =>
    (!category || s.category === category) && (!status || s.active === (status === 'active')) &&
    (String(s.id) === term || s.name.normalize('NFKC').toLowerCase().includes(term))) ?? [];

  return <main className="report-workspace page-shell csv-import school-master">
    <h2 className="csv-import-heading">登録高校編集</h2>
    <div className="school-tools">
      <label>高校検索<input type="search" placeholder="高校番号・高校名・学科・コース名" value={query} onChange={e => setQuery(e.target.value)}/></label>
      <label>区分<select value={category} onChange={e => setCategory(e.target.value)}><option value="">すべて</option>{options}</select></label>
      <label>表示対象<select value={status} onChange={e => setStatus(e.target.value)}>
        <option value="active">使用中のみ</option><option value="inactive">使用停止のみ</option><option value="">すべて</option>
      </select></label>
      <button className="csv-file-button" onClick={clear}>条件をクリア</button>
    </div>
    <div className="school-actions">
      <strong>登録高校一覧　{master ? rows.length + '件' : '読み込み中'}</strong>
      <button className="csv-file-button" disabled={!master || busy} onClick={() => download(master.schools, categories)}>番号対応表をCSV出力（使用中の全件）</button>
      <button className="csv-action" disabled={!master || busy} onClick={() => {setError(''); setEditing({active:true, category:'PUBLIC'});}}>高校を追加</button>
    </div>
    {!editing && error && <p role="alert">{error}　<button onClick={() => location.reload()}>再読み込み</button></p>}
    <div role="status">{message}</div>
    <div className="history-table-scroll">
      <table className="history-table">
        <thead><tr><th>高校番号 ↑</th><th>高校名（学科・コース）</th><th>区分</th><th>基準偏差値</th><th>操作</th></tr></thead>
        <tbody>{rows.map(s => <tr key={s.id}>
          <th scope="row">{s.id}</th><td>{s.name}{!s.active && ' 【使用停止】'}</td>
          <td>{categories[s.category]}</td><td>{s.deviation.toFixed(1)}</td>
          <td><button disabled={busy} onClick={() => {setError(''); setEditing(s);}}>編集</button>
            <button disabled={busy} onClick={() => {
              if (window.confirm('高校番号 ' + s.id + '　' + s.name + ' を' + (s.active ? '使用停止しますか？\n過去の成績CSVでは引き続き判定できます。' : '使用再開しますか？'))) {
                save({...s, active: !s.active}, true);
              }
            }}>{s.active ? '使用停止' : '使用再開'}</button></td>
        </tr>)}</tbody>
      </table>
    </div>
    {master && !rows.length && <p>該当する高校はありません。</p>}
    {editing && <Editor school={editing} categories={options} busy={busy} error={error}
      close={() => {setEditing(null); setError('');}} save={save}/>}
  </main>;
}
