export const DEFAULT_SECTION = 'overview'

export const SECTIONS = [
  { id: 'overview', label: 'Overview', hash: '#/overview' },
  { id: 'workouts', label: 'Workouts', hash: '#/workouts' },
  { id: 'nutrition', label: 'Nutrition', hash: '#/nutrition' },
  { id: 'body-weight', label: 'Body Weight', hash: '#/body-weight' },
  { id: 'progress', label: 'Progress', hash: '#/progress' },
]

const SECTION_IDS = new Set(SECTIONS.map((section) => section.id))

export function parseSectionFromHash(hash) {
  if (typeof hash !== 'string') {
    return DEFAULT_SECTION
  }

  const trimmed = hash.trim()
  if (!trimmed || trimmed === '#') {
    return DEFAULT_SECTION
  }

  const withoutHash = trimmed.startsWith('#') ? trimmed.slice(1) : trimmed
  const normalized = (withoutHash.startsWith('/') ? withoutHash.slice(1) : withoutHash)
    .split(/[?#]/, 1)[0]
    .replace(/\/+$/, '')
    .toLowerCase()

  return SECTION_IDS.has(normalized) ? normalized : DEFAULT_SECTION
}

export function sectionHash(sectionId) {
  const normalized = SECTION_IDS.has(sectionId) ? sectionId : DEFAULT_SECTION
  return `#/${normalized}`
}
