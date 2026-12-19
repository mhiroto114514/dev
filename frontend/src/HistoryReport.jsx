import {Fragment, useState} from 'react';
import PrintPages from './PrintPages';
import CsvImportForm from './CsvImportForm';
import {academies, academyName} from './academy';

const subjects = ['国', '数', '英', '理', '社'];
const fields = ['japanese', 'math', 'english', 'science', 'socialstudies'];
const deviation = value => value == null ? '—' : Number(value).toFixed(1);

export default function HistoryReport() {
  const [files, setFiles] = useState([]);
  const [result, setResult] = useState(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  async function submit(event) {
    event.preventDefault();
    if (!files.length || loading) return;
    setLoading(true);
    setResult(null);
    setError('');
    const body = new FormData();
    files.forEach(file => body.append('files', file));
    try {
      const response = await fetch('/api/judgements/csv-preview', {method: 'POST', body});
      const data = await response.json();
      if (!response.ok) throw new Error(data.message || 'CSVの取り込みに失敗しました。');
      setResult(data);
    } catch (ex) {
      setError(ex.message);
    } finally {
      setLoading(false);
    }
  }

  const students = new Map();
  for (const row of result?.ledgers ?? []) {
    if (!students.has(row.studentCode)) students.set(row.studentCode, {name: row.studentName, rows: new Map()});
    students.get(row.studentCode).rows.set(row.times, row);
  }

  // Keep the API's student-code order within each academy.
  const entries = Array.from(students);
  const groups = academies.map(name => entries.filter(([code]) => academyName(code) === name));

  return <main className="history-page report-workspace">
    <CsvImportForm multiple files={files} loading={loading} error={error} onSubmit={submit} canPrint={students.size > 0}
      onFilesChange={selection => {
        setFiles(selection);
        setResult(null);
        setError('');
      }}/>
    {result && <section className="history-results" aria-label="結果">
    <div className="report-screen-content">
        <h2 className="report-results-title">結果</h2>
      {groups.flat().map(([code, student]) => <HistoryStudent code={code} student={student} key={code}/>)}
    </div>
    <PrintPages groups={groups} perPage={5} landscape renderItem={([code, student]) => <HistoryStudent code={code} student={student} key={code}/>}/>
    </section>}
  </main>;
}

function HistoryStudent({code, student}) {
  return <section className="history-student">
      <div className="history-student-heading">
        <h2>氏名：{student.name}　 ID：{code}</h2>
        <strong className="history-academy">{academyName(code)}</strong>
      </div>
      <div className="history-table-scroll"><table className="history-table" aria-label={`${student.name}さんの全7回の成績`}>
        <colgroup><col style={{width: '4%'}}/>{Array.from({length: 12}, (_, i) => <col key={i} style={{width: '3%'}}/>)}
          {[0, 1, 2, 3, 4].map(i => <Fragment key={i}><col style={{width: '10.5%'}}/><col style={{width: '1.5%'}}/></Fragment>)}
        </colgroup>
        <thead><tr><th rowSpan={2}>回数</th><th colSpan={5}>得点</th><th colSpan={7}>偏差値</th><th colSpan={10}>志望校判定</th></tr>
          <tr>{[...subjects, ...subjects, '3教科', '5教科'].map((s, i) => <th key={i}>{s}</th>)}
            {['第一志望', '第二志望', '第三志望', '第四志望', '第五志望'].map(s => <th key={s} colSpan={2}>{s}</th>)}
          </tr></thead>
        <tbody>{Array.from({length: 7}, (_, i) => {
          const row = student.rows.get(i + 1);
          return <tr key={i}><th scope="row">第{i + 1}回</th>
            {fields.map(f => <td key={f}>{row ? row[`${f}Score`] ?? '—' : ''}</td>)}
            {fields.map(f => <td key={f}>{row ? deviation(row[`${f}Deviation`]) : ''}</td>)}
            <td>{row ? deviation(row.saitamaDeviationThree ?? row.threeSubjectDeviation) : ''}</td>
            <td>{row ? deviation(row.saitamaDeviationFive ?? row.fiveSubjectDeviation) : ''}</td>
            {[0, 1, 2, 3, 4].map(slot => {
              const choice = row?.results[slot];
              const course = choice?.courseName;
              const showCourse = course && course !== choice.schoolName && !course.startsWith(choice.schoolName);
              return <Fragment key={slot}><td className="history-school">{choice ? <>{choice.schoolName}{showCourse && <><br/>{course}</>}</> : row ? '—' : ''}</td>
                <td className="history-grade">{choice?.judgement ?? (row ? '—' : '')}</td></Fragment>;
            })}
          </tr>;
        })}</tbody>
      </table></div>
    </section>;
}
