import { useEffect, useId, useMemo, useRef, useState } from 'react'
import { formatLocalCalendarDate } from '../utils/dashboardMetrics'
import { nutritionLabels } from '../utils/logMeasurements'
import { groupNutritionLogsByDate } from '../utils/sectionInsights'
import NutritionEntryDialog from './NutritionEntryDialog'
import './NutritionHistory.css'

const DAILY_TOTAL_FIELDS = [
  { key: 'calories', label: 'Calories', unit: 'kcal' },
  { key: 'protein', label: 'Protein', unit: 'g' },
  { key: 'carbs', label: 'Carbs', unit: 'g' },
  { key: 'fat', label: 'Fat', unit: 'g' },
]

function NutritionHistory({ collection: { records: logs, loading, error, refresh } }) {
  const listId = useId()
  const headingRef = useRef(null)
  const retrying = useRef(false)
  const [action, setAction] = useState(null)
  const [notice, setNotice] = useState('')
  const todayDate = formatLocalCalendarDate()

  const groups = useMemo(
    () => groupNutritionLogsByDate(logs, todayDate),
    [logs, todayDate],
  )

  useEffect(() => {
    if (!loading) {
      retrying.current = false
    }
  }, [loading, error])

  function handleRetry() {
    if (loading || retrying.current || typeof refresh !== 'function') return
    retrying.current = true
    refresh()
  }

  function openDialog(mode, entry, opener) {
    setNotice('')
    setAction({ mode, entry, opener })
  }

  function dismissDialog() {
    if (action.opener.isConnected) action.opener.focus()
    setAction(null)
  }

  function finishMutation() {
    setNotice(action.mode === 'delete' ? 'Nutrition entry deleted.' : 'Nutrition entry updated.')
    setAction(null)
    headingRef.current?.focus()
    refresh()
  }

  return (
    <section className="nutrition-history-section" aria-busy={loading}>
      <h2 ref={headingRef} tabIndex={-1}>Nutrition History</h2>

      {notice && <p className="success-message" role="status">{notice}</p>}
      {loading && <p className="status-message" role="status">Loading nutrition history...</p>}
      {error && (
        <div className="collection-error-row">
          <p className="error-message" role="alert">Error: {error}</p>
          {typeof refresh === 'function' && (
            <button
              type="button"
              className="retry-button"
              aria-label="Retry loading nutrition history"
              onClick={handleRetry}
              disabled={loading}
            >
              Retry
            </button>
          )}
        </div>
      )}

      {!loading && !error && (
        groups.length === 0 ? (
          <p className="status-message">No nutrition records logged yet.</p>
        ) : (
          <div className="nutrition-history-list">
            {groups.map((group) => {
              const isUndated = group.date === null
              const groupKey = group.date ?? 'date-unavailable'
              const groupHeadingId = `${listId}-${groupKey}`
              const entryCount = group.entries.length
              const aggregatedCount = group.summary?.entryCount ?? entryCount
              const hasDeduplicatedEntries = Boolean(group.summary) && aggregatedCount !== entryCount

              return (
                <section
                  key={groupKey}
                  className="nutrition-date-group"
                  aria-labelledby={groupHeadingId}
                >
                  <header className="nutrition-date-group__header">
                    <div className="nutrition-date-group__title-row">
                      <h3 id={groupHeadingId} className="nutrition-date-group__heading">
                        {isUndated ? 'Date unavailable' : <time dateTime={group.date}>{group.date}</time>}
                      </h3>
                      {group.isToday && (
                        <span className="nutrition-date-group__badge">Today</span>
                      )}
                    </div>
                    <p className="nutrition-date-group__count">
                      {entryCount} {entryCount === 1 ? 'entry' : 'entries'}
                      {hasDeduplicatedEntries
                        ? ` · Daily total uses ${aggregatedCount} unique ${aggregatedCount === 1 ? 'entry' : 'entries'}`
                        : ''}
                      {group.summary && group.summary.incompleteEntries > 0
                        ? ` (${group.summary.incompleteEntries} missing some nutrient values)`
                        : ''}
                    </p>
                  </header>

                  {group.summary && (
                    <div
                      className="nutrition-date-group__totals"
                      role="group"
                      aria-label={`Daily nutrition totals for ${group.date}`}
                    >
                      <p className="nutrition-date-group__totals-label">Daily total</p>
                      <dl className="nutrition-date-group__totals-grid">
                        {DAILY_TOTAL_FIELDS.map(({ key, label, unit }) => {
                          const total = group.summary.totals[key]
                          return (
                            <div key={key} className="nutrition-date-group__total-item">
                              <dt>{label}</dt>
                              <dd>
                                {total === null ? (
                                  <span className="nutrition-date-group__unavailable">Unavailable</span>
                                ) : (
                                  <strong>{total} {unit}</strong>
                                )}
                              </dd>
                            </div>
                          )
                        })}
                      </dl>
                    </div>
                  )}

                  <ul className="nutrition-date-group__entries">
                    {group.entries.map((item, index) => {
                      const entryLabel = group.date ? 'nutrition entry for ' + group.date : 'undated nutrition entry'
                      return (
                        <li
                          key={item.id != null ? `${item.id}-${index}` : `nutrition-${groupKey}-${index}`}
                          className="nutrition-history-item"
                        >
                          <span className="nutrition-item-date">{group.date ?? 'Date unavailable'}</span>
                          <div className="nutrition-values">
                            {nutritionLabels(item).map(label => <span key={label}>{label}</span>)}
                          </div>
                          {item.id != null && (
                            <div className="log-entry-actions">
                              <button type="button" className="log-action" aria-label={'Edit ' + entryLabel}
                                onClick={event => openDialog('edit', item, event.currentTarget)}>
                                Edit
                              </button>
                              <button type="button" className="log-action log-action--danger"
                                aria-label={'Delete ' + entryLabel}
                                onClick={event => openDialog('delete', item, event.currentTarget)}>
                                Delete
                              </button>
                            </div>
                          )}
                        </li>
                      )
                    })}
                  </ul>
                </section>
              )
            })}
          </div>
        )
      )}

      {action && (
        <NutritionEntryDialog entry={action.entry} mode={action.mode} onDismiss={dismissDialog}
          onSuccess={finishMutation} />
      )}
    </section>
  )
}

export default NutritionHistory
