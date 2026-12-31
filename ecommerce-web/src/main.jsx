import { createRoot } from 'react-dom/client'
import { connect } from './api'
import App from './App.jsx'
import './styles.css'

const root = createRoot(document.getElementById('root'))
if (location.pathname === '/shop' || location.pathname === '/shop/') {
  document.title = 'Commerce Lab · 商城'
  import('./shop/Shop.jsx').then(({ default: Shop }) => root.render(<Shop />))
} else {
  connect().then((api) => root.render(<App api={api} />))
}
