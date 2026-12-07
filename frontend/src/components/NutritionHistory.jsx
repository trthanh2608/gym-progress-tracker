import { useEffect, useRef, useState } from 'react'
import { nutritionLabels } from '../utils/logMeasurements'
import NutritionEntryDialog from './NutritionEntryDialog'
import './NutritionHistory.css'

function NutritionHistory({ collection: { records: logs, loading, error, refresh } }) {
  const headingRef = useRef(null)
  const retrying = useRef(false)
  const [action, setAction] = useState(null)
  const [notice, setNotice] = useState('')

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
        logs.length === 0 ? (
          <p className="status-message">No nutrition records logged yet.</p>
        ) : (
          <ul className="nutrition-history-list">
            {logs.map((item, index) => {
              const entryLabel = item.logDate ? 'nutrition entry for ' + item.logDate : 'undated nutrition entry'
              return (
                <li key={item.id ?? `nutrition-${index}`} className="nutrition-history-item">
                  <span className="nutrition-item-date">{item.logDate ?? 'Date unavailable'}</span>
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
