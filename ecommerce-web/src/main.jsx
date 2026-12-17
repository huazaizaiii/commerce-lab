import { createRoot } from 'react-dom/client'
import { connect } from './api'
import App from './App.jsx'
import './styles.css'

connect().then((api) => createRoot(document.getElementById('root')).render(<App api={api} />))
