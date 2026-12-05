import { nutritionLabels } from '../utils/logMeasurements'

function NutritionHistory({ collection: { records: logs, loading, error } }) {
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
            {logs.map((item, index) => (
              <li key={item.id || `nutrition-${index}`} className="nutrition-history-item">
                <span className="nutrition-item-date">{item.logDate ?? 'Date unavailable'}</span>
                <div className="nutrition-values">
                  {nutritionLabels(item).map(label => <span key={label}>{label}</span>)}
                </div>
              </li>
            ))}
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
