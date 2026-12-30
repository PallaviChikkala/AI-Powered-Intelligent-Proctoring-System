import axios from 'axios';

const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL || '/api').replace(/\/+$/, '');

export const api = axios.create({
  baseURL: API_BASE_URL,
  timeout: 20000,
  withCredentials: true
});

api.interceptors.request.use((config) => {
  try {
    const tabToken = sessionStorage.getItem('uniproctor_tab_token');
    if (tabToken && !config.headers?.Authorization) {
      config.headers = config.headers || {};
      config.headers.Authorization = `Bearer ${tabToken}`;
    }
  } catch {}
  return config;
});

api.interceptors.response.use(
  (response) => response,
  (error) => {
    const status = error?.response?.status;
    const serverMsg = error?.response?.data?.message;
    const message =
      serverMsg ||
      (status === 500 && !error?.response?.data
        ? 'Backend API server is not responding on port 8080. Please start the Spring Boot backend.'
        : error?.message) ||
      'An unexpected server communication error occurred.';
    return Promise.reject(new Error(message));
  }
);
