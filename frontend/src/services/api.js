const API_BASE_URL = 'http://localhost:8080/api';

export async function getExercises() {
  const response = await fetch(`${API_BASE_URL}/exercises`);

  if (!response.ok) {
    throw new Error(`Failed to fetch exercises: ${response.status} ${response.statusText}`);
  }

  return response.json();
}
