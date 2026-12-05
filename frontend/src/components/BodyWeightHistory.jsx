import { useRef, useState } from 'react'
import BodyWeightEntryDialog from './BodyWeightEntryDialog'
import { bodyWeightLabel } from '../utils/logMeasurements'

function BodyWeightHistory({ collection: { records: logs, loading, error, refresh } }) {
  const headingRef = useRef(null)
  const [action, setAction] = useState(null)
  const [notice, setNotice] = useState('')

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
    <section className="body-weight-history-section">
      <h2 ref={headingRef} tabIndex={-1}>Body Weight History</h2>

      {notice && <p className="success-message" role="status">{notice}</p>}
      {loading && <p className="status-message">Loading body weight history...</p>}

      {error && <p className="error-message">Error: {error}</p>}

      {!loading && !error && (
        logs.length === 0 ? (
          <p className="status-message">No body weight records logged yet.</p>
        ) : (
          <ul className="body-weight-history-list">
            {logs.map((item, index) => {
              const label = item.logDate ? 'measurement for ' + item.logDate : 'undated measurement'
              return (
                <li key={item.id || `weight-${index}`} className="body-weight-history-item">
                  <div className="weight-item-details">
                    <span className="weight-item-date">{item.logDate ?? 'Date unavailable'}</span>
                    <span className="weight-item-value"><strong>{bodyWeightLabel(item.weight)}</strong></span>
                  </div>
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
            })}
          </ul>
        )
      )}

      {action && (
        <BodyWeightEntryDialog entry={action.entry} mode={action.mode} onDismiss={dismissDialog}
          onSuccess={finishMutation} />
      )}

      <style>{`
        .body-weight-history-section {
          margin-top: 48px;
          text-align: left;
        }

        .body-weight-history-section h2 {
          font-size: 22px;
          font-weight: 600;
          margin: 0 0 16px;
          color: var(--text-h);
        }

        .body-weight-history-list {
          list-style: none;
          padding: 0;
          margin: 0;
          display: grid;
          grid-template-columns: repeat(auto-fill, minmax(min(100%, 220px), 1fr));
          gap: 16px;
        }

        .body-weight-history-item {
          background: var(--bg);
          border: 1px solid var(--border);
          border-radius: 8px;
          padding: 16px;
          display: flex;
          flex-direction: column;
          gap: 8px;
          box-shadow: var(--shadow);
          transition: border-color 0.2s ease, transform 0.2s ease;
        }

        .body-weight-history-item:hover {
          border-color: var(--accent);
          transform: translateY(-2px);
        }

        .weight-item-details {
          display: flex;
          flex-wrap: wrap;
          justify-content: space-between;
          align-items: center;
          gap: 6px;
          overflow-wrap: anywhere;
        }

        .body-weight-history-item .log-entry-actions {
          margin-top: auto;
        }

        .weight-item-date {
          font-size: 14px;
          font-weight: 500;
          color: var(--text);
        }

        .weight-item-value {
          font-size: 15px;
          color: var(--text-h);
          background-color: var(--accent-bg, rgba(59, 130, 246, 0.1));
          border: 1px solid var(--border);
          border-radius: 6px;
          padding: 4px 10px;
        }

        .weight-item-value strong {
          color: var(--accent);
          font-weight: 600;
        }
      `}</style>
    </section>
  )
}

export default BodyWeightHistory
