import { useEffect, useMemo, useRef, useState } from 'react'
import BodyWeightEntryDialog from './BodyWeightEntryDialog'
import { resolveLogDate } from '../utils/dashboardMetrics'
import { bodyWeightLabel, isValidBodyWeight, parseNumericId } from '../utils/logMeasurements'
import { summarizeBodyWeightHistory } from '../utils/sectionInsights'
import './BodyWeightHistory.css'

function BodyWeightHistory({ collection: { records: logs, loading, error, refresh } }) {
  const headingRef = useRef(null)
  const retrying = useRef(false)
  const [action, setAction] = useState(null)
  const [notice, setNotice] = useState('')

  const summary = useMemo(() => summarizeBodyWeightHistory(logs), [logs])
  const duplicateCountByDate = useMemo(
    () => new Map(summary.duplicateDates.map(({ date, count }) => [date, count])),
    [summary.duplicateDates],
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
    setNotice(action.mode === 'delete' ? 'Body weight measurement deleted.' : 'Body weight measurement updated.')
    setAction(null)
    headingRef.current?.focus()
    refresh()
  }

  return (
    <section className="body-weight-history-section" aria-busy={loading}>
      <h2 ref={headingRef} tabIndex={-1}>Body Weight History</h2>

      {notice && <p className="success-message" role="status">{notice}</p>}
      {loading && <p className="status-message" role="status">Loading body weight history...</p>}

      {error && (
        <div className="collection-error-row">
          <p className="error-message" role="alert">Error: {error}</p>
          {typeof refresh === 'function' && (
            <button
              type="button"
              className="retry-button"
              aria-label="Retry loading body weight history"
              onClick={handleRetry}
              disabled={loading}
            >
              Retry
            </button>
          )}
        </div>
      )}

      {!loading && !error && (
        logs.length === 0 ? (
          <p className="status-message">No body weight records logged yet.</p>
        ) : (
          <ul className="body-weight-history-list">
            {(() => {
              const markedRepresentativeDates = new Set()
              return logs.map((item, index) => {
                const resolvedDate = resolveLogDate(item)
                const label = resolvedDate ? 'measurement for ' + resolvedDate : 'undated measurement'
                const duplicateCount = resolvedDate ? (duplicateCountByDate.get(resolvedDate) ?? 0) : 0
                const representativeId = resolvedDate ? summary.latestIdsByDate[resolvedDate] : null
                let isRepresentative = false
                if (
                  duplicateCount >= 2 &&
                  representativeId != null &&
                  isValidBodyWeight(item.weight) &&
                  parseNumericId(item.id) === representativeId &&
                  !markedRepresentativeDates.has(resolvedDate)
                ) {
                  markedRepresentativeDates.add(resolvedDate)
                  isRepresentative = true
                }

                return (
                  <li
                    key={item.id != null ? `${item.id}-${index}` : `weight-${index}`}
                    className="body-weight-history-item"
                  >
                    <div className="weight-item-details">
                      <span className="weight-item-date">{resolvedDate ?? 'Date unavailable'}</span>
                      <span className="weight-item-value"><strong>{bodyWeightLabel(item.weight)}</strong></span>
                    </div>
                    {duplicateCount >= 2 && (
                      <div className="weight-item-badges">
                        <span className="weight-item-badge">Multiple on date ({duplicateCount})</span>
                        {isRepresentative && (
                          <span className="weight-item-badge weight-item-badge--representative">
                            Daily latest
                          </span>
                        )}
                      </div>
                    )}
                    {item.id != null && (
                      <div className="log-entry-actions">
                        <button type="button" className="log-action" aria-label={'Edit ' + label}
                          onClick={event => openDialog('edit', item, event.currentTarget)}>
                          Edit
                        </button>
                        <button type="button" className="log-action log-action--danger" aria-label={'Delete ' + label}
                          onClick={event => openDialog('delete', item, event.currentTarget)}>
                          Delete
                        </button>
                      </div>
                    )}
                  </li>
                )
              })
            })()}
          </ul>
        )
      )}

      {action && (
        <BodyWeightEntryDialog entry={action.entry} mode={action.mode} onDismiss={dismissDialog}
          onSuccess={finishMutation} />
      )}
    </section>
  )
}

export default BodyWeightHistory
