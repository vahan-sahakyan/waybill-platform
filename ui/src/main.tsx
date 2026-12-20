import { StrictMode, useSyncExternalStore } from 'react';
import { createRoot } from 'react-dom/client';
import { login, logout, type Me } from './auth';
import { DeclarationPage } from './DeclarationPage';
import { Editor } from './Editor';
import { Officer } from './Officer';
import { Trader } from './Trader';
import { TruckMap } from './TruckMap';
import './style.css';

const onHash = (changed: () => void) => {
  addEventListener('hashchange', changed);
  return () => removeEventListener('hashchange', changed);
};

function App({ me }: { me: Me }) {
  const [, page, id] = useSyncExternalStore(onHash, () => location.hash).split('/');
  let content = me.officer ? <Officer /> : <Trader />;
  if (page === 'declarations' && id) content = <DeclarationPage key={id} id={id} me={me} />;
  else if (page === 'new' && !me.officer) content = <Editor />;
  else if (page === 'trucks' && me.officer) content = <TruckMap />;
  return (
    <>
      <nav>
        <a className="brand" href="#/">Waybill</a>
        <a href="#/">Declarations</a>
        {me.officer && <a href="#/trucks">Trucks</a>}
        <span className="who">{me.name}</span>
        <button className="link" onClick={logout}>Log out</button>
      </nav>
      <main>{content}</main>
    </>
  );
}

const root = createRoot(document.getElementById('root')!);
login()
  .then(me => me && root.render(<StrictMode><App me={me} /></StrictMode>))
  .catch(e => root.render(<main><p className="failure">Login failed: {e.message}. <a href="/">Try again</a></p></main>));
