export const academies = ['花咲スクール', '志成桜塾'];

export function academyName(studentCode) {
  return /^[0-9]{6}$/.test(String(studentCode)) ? academies[1] : academies[0];
}
