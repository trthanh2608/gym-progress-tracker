import { useState, useEffect } from 'react'
import { getNutritionLogs } from '../services/api'

function NutritionHistory({ refreshKey }) {
  const [logs, setLogs] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)

  useEffect(() => {
    async function loadLogs() {
      setLoading(true)
      setError(null)
      try {
        const data = await getNutritionLogs()
        // sort newest first
        const sorted = (data || []).slice().sort((a, b) => {
          const dateA = new Date(a.logDate || a.measurementDate || 0)
          const dateB = new Date(b.logDate || b.measurementDate || 0)
          return dateB - dateA
        })
        setLogs(sorted)
      } catch (err) {
        setError(err.message || 'Failed to load nutrition history.')
      } finally {
        setLoading(false)
      }
    }
    loadLogs()
  }, [refreshKey])

  return (
    <section className="nutrition-history-section">
      <h2>Nutrition History</h2>

      {loading && <p className="status-message">Loading nutrition history...</p>}
      {error && <p className="error-message">Error: {error}</p>}

      {!loading && !error && (
        logs.length === 0 ? (
          <p className="status-message">No nutrition records logged yet.</p>
        ) : (
          <ul className="nutrition-history-list">
            {logs.map((item, index) => {
              const displayDate = item.logDate || item.measurementDate || 'N/A'
              return (
                <li key={item.id || `nutrition-${index}`} className="nutrition-history-item">
                  <span className="nutrition-item-date">{displayDate}</span>
                  <div className="nutrition-values">
                    <span>{item.calories} kcal</span>
                    <span>{item.protein} g protein</span>
                    <span>{item.carbs} g carbs</span>
                    <span>{item.fat} g fat</span>
                  </div>
                </li>
              )
            })}
          </ul>
        )
      )}

      <style>{`
        .nutrition-history-section { margin-top: 48px; text-align: left; }
        .nutrition-history-section h2 { font-size: 22px; font-weight: 600; margin: 0 0 16px; color: var(--text-h); }
        .nutrition-history-list { list-style: none; padding: 0; margin: 0; display: grid; grid-template-columns: repeat(auto-fill, minmax(260px, 1fr)); gap: 16px; }
        .nutrition-history-item { background: var(--bg); border: 1px solid var(--border); border-radius: 8px; padding: 16px; display: flex; flex-direction: column; gap: 8px; box-shadow: var(--shadow); transition: border-color 0.2s ease, transform 0.2s ease; }
        .nutrition-history-item:hover { border-color: var(--accent); transform: translateY(-2px); }
        .nutrition-item-date { font-size: 14px; font-weight: 500; color: var(--text); }
        .nutrition-values { display: flex; flex-wrap: wrap; gap: 4px; font-size: 13px; color: var(--text-h); }
        .nutrition-values span { background: var(--accent-bg, rgba(59,130,246,0.1)); border: 1px solid var(--border); border-radius: 4px; padding: 2px 6px; }
      `}</style>
    </section>
  )
}

export default NutritionHistory
