import { UserManager, WebStorageStateStore } from 'oidc-client-ts';

const manager = new UserManager({
  authority: import.meta.env.VITE_LOGIN ?? 'http://localhost:8096/realms/waybill',
  client_id: 'waybill-ui',
  redirect_uri: `${location.origin}/`,
  post_logout_redirect_uri: `${location.origin}/`,
  scope: 'openid',
  userStore: new WebStorageStateStore({ store: sessionStorage }),
});

export type Me = { name: string; officer: boolean };

/** Sends the browser to the login page, or finishes the login when it comes back. */
export async function login(): Promise<Me | null> {
  const query = new URLSearchParams(location.search);
  if (query.has('state') && (query.has('code') || query.has('error'))) {
    await manager.signinCallback();
    history.replaceState(null, '', '/');
  }
  const user = await manager.getUser();
  if (!user || user.expired) {
    await manager.signinRedirect();
    return null;
  }
  const claims = JSON.parse(atob(user.access_token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')));
  // only decides what is shown, the services check the role themselves
  return { name: claims.preferred_username, officer: claims.roles.includes('OFFICER') };
}

export const token = async () => (await manager.getUser())?.access_token;

let leaving = false;

/** Only the first one counts: a request that fails during a logout must not log in again. */
function leave(how: () => Promise<void>) {
  if (!leaving) {
    leaving = true;
    how().catch(() => location.reload());
  }
  // the page is about to go, so nobody gets an answer
  return new Promise<never>(() => {});
}

export const loginAgain = () => leave(() => manager.signinRedirect());
export const logout = () => leave(() => manager.signoutRedirect());
