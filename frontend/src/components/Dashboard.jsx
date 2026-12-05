import { bodyWeightLabel, isValidBodyWeight, nutritionLabels } from '../utils/logMeasurements'

function SummaryCard({ title, resource, description, children }) {
  return (
    <article className="dashboard-card" aria-busy={resource.loading}>
      <h3>{title}</h3>
      {resource.loading ? (
        <p className="dashboard-state" role="status">Loading {description}…</p>
      ) : resource.error ? (
        <>
          <p className="dashboard-error" role="alert">Could not load {description}.</p>
          <button type="button" className="dashboard-retry" aria-label={'Retry ' + description}
            onClick={() => resource.refresh()}>
            Retry
          </button>
        </>
      ) : children}
    </article>
  )
}

export default function Dashboard({ workouts, bodyWeights, nutrition }) {
  const latestWeight = bodyWeights.records.find(record => record.logDate && isValidBodyWeight(record.weight))
  const latestNutrition = nutrition.records[0]

  return (
    <section className="dashboard-section" aria-labelledby="dashboard-title">
      <h2 className="dashboard-title" id="dashboard-title">Dashboard Overview</h2>
      <div className="dashboard-grid">
        <SummaryCard title="Total Workouts" resource={workouts} description="workouts">
          <p className="dashboard-value">{workouts.records.length}</p>
        </SummaryCard>
        <SummaryCard title="Latest Body Weight" resource={bodyWeights} description="body weight">
          {latestWeight ? (
            <>
              <p className="dashboard-value">{bodyWeightLabel(latestWeight.weight)}</p>
              <time className="dashboard-date" dateTime={latestWeight.logDate}>{latestWeight.logDate}</time>
            </>
          ) : (
            <p className="dashboard-state">
              {bodyWeights.records.length ? 'No valid dated weight measurements.' : 'No weight logged yet.'}
            </p>
          )}
        </SummaryCard>
        <SummaryCard title="Latest Nutrition" resource={nutrition} description="nutrition">
          {latestNutrition?.logDate ? (
            <>
              <ul className="dashboard-nutrients">
                {nutritionLabels(latestNutrition).map(label => <li key={label}>{label}</li>)}
              </ul>
              <time className="dashboard-date" dateTime={latestNutrition.logDate}>{latestNutrition.logDate}</time>
            </>
          ) : (
            <p className="dashboard-state">
              {latestNutrition ? 'No dated nutrition records.' : 'No nutrition logged yet.'}
            </p>
          )}
        </SummaryCard>
      </div>
      <style>{`
        .dashboard-section { margin-top: 48px; text-align: left; }
        .dashboard-title { font-size: 22px; font-weight: 600; margin: 0 0 16px; color: var(--text-h); }
        .dashboard-grid {
          display: grid;
          grid-template-columns: repeat(auto-fit, minmax(min(100%, 230px), 1fr));
          gap: 16px;
        }
        .dashboard-card {
          background: var(--bg);
          border: 1px solid var(--border);
          border-radius: 12px;
          padding: 16px;
          box-shadow: var(--shadow);
          overflow-wrap: anywhere;
        }
        .dashboard-card h3 { font-size: 15px; margin: 0 0 8px; color: var(--text-h); }
        .dashboard-value { font-size: 20px; font-weight: 600; color: var(--text-h); }
        .dashboard-state, .dashboard-error, .dashboard-nutrients { font-size: 0.9rem; }
        .dashboard-date { display: block; margin-top: 4px; font-size: 0.8rem; color: var(--text); }
        .dashboard-nutrients {
          display: grid;
          grid-template-columns: repeat(2, minmax(0, 1fr));
          gap: 2px 12px;
          margin: 0;
          padding: 0;
          list-style: none;
          color: var(--text-h);
        }
        .dashboard-retry {
          margin: 6px 0 0;
          padding: 4px 10px;
          font: inherit;
          font-size: 0.85rem;
          color: var(--text-h);
          background: var(--accent-bg);
          border: 1px solid var(--accent-border);
          border-radius: 6px;
          cursor: pointer;
        }
        .dashboard-retry:focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }
      `}</style>
    </section>
  )
}
