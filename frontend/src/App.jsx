import Header from './components/Header'
import DashboardCard from './components/DashboardCard'
import './App.css'

function App() {
  return (
    <div className="app-container">
      <Header />

      <main className="cards-grid">
        <DashboardCard
          title="Workout"
          description="Log and review your training sessions, exercises, sets, and reps."
        />
        <DashboardCard
          title="Nutrition"
          description="Monitor your daily meals, calories, and macronutrient targets."
        />
        <DashboardCard
          title="Body Weight"
          description="Record your weight entries and follow your long-term progress."
        />
      </main>
    </div>
  )
}

export default App
