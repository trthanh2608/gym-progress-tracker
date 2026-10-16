import { useEffect, useState } from 'react';
import { getExerciseProgress } from '../services/api';

/**
 * Simple SVG line chart showing weight over time for a given exercise.
 * Props:
 *  - exerciseId: number – ID of the exercise to fetch progress for.
 */
export default function ExerciseProgressChart({ exerciseId }) {
  const [data, setData] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);

  useEffect(() => {
    let cancelled = false;
    async function load() {
      setLoading(true);
      setError(null);
      try {
        const points = await getExerciseProgress(exerciseId);
        if (!cancelled) {
          const sorted = (points || []).slice().sort((a, b) => new Date(a.date) - new Date(b.date));
          setData(sorted);
        }
      } catch (e) {
        if (!cancelled) setError(e.message || 'Failed to load progress');
      } finally {
        if (!cancelled) setLoading(false);
      }
    }
    load();
    return () => { cancelled = true; };
  }, [exerciseId]);

  if (loading) return <p className="status-message">Loading progress…</p>;
  if (error) return <p className="error-message">Error: {error}</p>;
  if (!data || data.length === 0) return <p className="status-message">No progress data available.</p>;

  const width = 300;
  const height = 150;
  const padding = 30;

  const dates = data.map(d => new Date(d.date));
  const weights = data.map(d => d.weight);

  const minDate = Math.min(...dates);
  const maxDate = Math.max(...dates);
  const minWeight = Math.min(...weights);
  const maxWeight = Math.max(...weights);

  const dateRange = maxDate - minDate || 1;
  const weightRange = maxWeight - minWeight || 1;

  const points = data.map(d => {
    const x = padding + ((new Date(d.date) - minDate) / dateRange) * (width - 2 * padding);
    const y = height - padding - ((d.weight - minWeight) / weightRange) * (height - 2 * padding);
    return { x, y, date: d.date, weight: d.weight };
  });

  const linePath = points.reduce((acc, pt, i) => i === 0 ? `M ${pt.x} ${pt.y}` : `${acc} L ${pt.x} ${pt.y}`, '');

  const xLabels = [];
  if (points.length) {
    const first = points[0];
    const last = points[points.length - 1];
    const midIdx = Math.floor(points.length / 2);
    const mid = points[midIdx];
    xLabels.push({ x: first.x, label: new Date(first.date).toLocaleDateString() });
    if (midIdx !== 0 && midIdx !== points.length - 1) {
      xLabels.push({ x: mid.x, label: new Date(mid.date).toLocaleDateString() });
    }
    xLabels.push({ x: last.x, label: new Date(last.date).toLocaleDateString() });
  }

  const yLabels = [
    { y: height - padding, label: `${minWeight}kg` },
    { y: padding, label: `${maxWeight}kg` },
  ];

  return (
    <div className="exercise-progress-chart" style={{ marginTop: '24px' }}>
      <svg width="100%" height="auto" viewBox={`0 0 ${width} ${height}`}>
        <line x1={padding} y1={height - padding} x2={width - padding} y2={height - padding} stroke="var(--border)" />
        <line x1={padding} y1={padding} x2={padding} y2={height - padding} stroke="var(--border)" />
        <path d={linePath} fill="none" stroke="var(--accent)" strokeWidth="2" />
        {points.map((pt, i) => (
          <circle key={i} cx={pt.x} cy={pt.y} r="3" fill="var(--accent)" />
        ))}
        {xLabels.map((l, i) => (
          <text key={i} x={l.x} y={height - padding + 15} textAnchor="middle" fill="var(--text)" fontSize="10">
            {l.label}
          </text>
        ))}
        {yLabels.map((l, i) => (
          <text key={i} x={padding - 5} y={l.y + 4} textAnchor="end" fill="var(--text)" fontSize="10">
            {l.label}
          </text>
        ))}
      </svg>
    </div>
  );
}
