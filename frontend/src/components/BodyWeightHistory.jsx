import { useState, useEffect } from 'react'
import { getBodyWeightLogs } from '../services/api'

function BodyWeightHistory({ refreshKey }) {
  const [logs, setLogs] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)

  useEffect(() => {
    async function loadLogs() {
      setLoading(true)
      setError(null)
      try {
        const data = await getBodyWeightLogs()
        // Ensure records are sorted by date descending (newest first)
        const sorted = (data || []).slice().sort((a, b) => {
          const dateA = new Date(a.logDate || a.measurementDate || 0)
          const dateB = new Date(b.logDate || b.measurementDate || 0)
          return dateB - dateA
        })
        setLogs(sorted)
      } catch (err) {
        setError(err.message || 'Failed to load body weight history.')
      } finally {
        setLoading(false)
      }
    }

    loadLogs()
  }, [refreshKey])

  return (
    <section className="body-weight-history-section">
      <h2>Body Weight History</h2>

      {loading && <p className="status-message">Loading body weight history...</p>}

      {error && <p className="error-message">Error: {error}</p>}

      {!loading && !error && (
        logs.length === 0 ? (
          <p className="status-message">No body weight records logged yet.</p>
        ) : (
          <ul className="body-weight-history-list">
            {logs.map((item, index) => {
              const displayDate = item.logDate || item.measurementDate || 'N/A'
              return (
                <li key={item.id || `weight-${index}`} className="body-weight-history-item">
                  <span className="weight-item-date">{displayDate}</span>
                  <span className="weight-item-value">
                    <strong>{item.weight}</strong> kg
                  </span>
                </li>
              )
            })}
          </ul>
        )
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
          grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
          gap: 16px;
        }

        .body-weight-history-item {
          background: var(--bg);
          border: 1px solid var(--border);
          border-radius: 8px;
          padding: 16px;
          display: flex;
          justify-content: space-between;
          align-items: center;
          box-shadow: var(--shadow);
          transition: border-color 0.2s ease, transform 0.2s ease;
        }

        .body-weight-history-item:hover {
          border-color: var(--accent);
          transform: translateY(-2px);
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
