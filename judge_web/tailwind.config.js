/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      colors: {
        parkar: {
          bg: '#0B1420',
          secondary: '#071321',
          surface: '#112438',
          border: '#1F3A56',
          lime: '#B6FF35',
          yellow: '#FFD43B',
          blue: '#42A5F5',
          red: '#FF4D4D',
        },
      },
    },
  },
  plugins: [],
};
