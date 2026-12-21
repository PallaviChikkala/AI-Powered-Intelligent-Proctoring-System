import axios from 'axios';

export const api = axios.create({
  baseURL: '/api',
  timeout: 20000
});

api.interceptors.response.use(
  (response) => response,
  (error) => {
    const message =
      error?.response?.data?.message ||
      error?.message ||
      'An unexpected server communication error occurred.';
    return Promise.reject(new Error(message));
  }
);
