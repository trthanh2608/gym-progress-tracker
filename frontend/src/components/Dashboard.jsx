import { bodyWeightLabel, isValidBodyWeight, nutritionLabels } from '../utils/logMeasurements'
import './Dashboard.css'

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
    </section>
  )
}
