import React, { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useSelector } from 'react-redux';
import { clearAuth } from '../store';
import api from '../api/http';
import {
  Bell, Heart, LogOut, Menu, Moon, Package, ShoppingBag,
  Sun, UserRound, Users, X, CheckCheck, ArrowUpRight
} from 'lucide-react';

const countLabel = (value) => value > 99 ? '99+' : String(value);

export default function Navbar({ dark, setDark }) {
  const user = useSelector((state) => state.auth.user);
  const navigate = useNavigate();
  const [mobileOpen, setMobileOpen] = useState(false);
  const [notificationOpen, setNotificationOpen] = useState(false);
  const [notifications, setNotifications] = useState([]);
  const [unreadCount, setUnreadCount] = useState(0);
  const [unreadByType, setUnreadByType] = useState({});
  const [cartCount, setCartCount] = useState(0);
  const [notificationsLoading, setNotificationsLoading] = useState(false);
  const admin = user?.role === 'ADMIN';

  const closeMobileMenu = () => setMobileOpen(false);
  const goToProfile = () => {
    closeMobileMenu();
    navigate(admin ? '/admin' : '/profile');
  };

  const loadNotifications = useCallback(async () => {
    if (!user) return;
    try {
      const response = await api.get('/notifications', { params: { limit: 10 } });
      setNotifications(response.data?.items || []);
      setUnreadCount(Number(response.data?.unreadCount || 0));
      setUnreadByType(response.data?.unreadByType || {});
    } catch {
      // Notification failures should not block shopping or navigation.
    }
  }, [user?.id, user?.email]);

  const loadCartCount = useCallback(async () => {
    if (!user || admin) return;
    try {
      const response = await api.get('/cart');
      const quantity = (response.data?.items || []).reduce(
        (total, item) => total + Number(item.quantity || 0), 0
      );
      setCartCount(quantity);
    } catch {
      setCartCount(0);
    }
  }, [user?.id, user?.email, admin]);

  useEffect(() => {
    if (!user) {
      setNotifications([]);
      setUnreadCount(0);
      setUnreadByType({});
      setCartCount(0);
      return undefined;
    }

    loadNotifications();
    loadCartCount();
    const refreshCart = () => loadCartCount();
    const refreshNotifications = () => loadNotifications();
    window.addEventListener('shopsphere:cart-updated', refreshCart);
    window.addEventListener('shopsphere:notifications-updated', refreshNotifications);
    const timer = window.setInterval(() => {
      loadNotifications();
      loadCartCount();
    }, 30000);
    return () => {
      window.clearInterval(timer);
      window.removeEventListener('shopsphere:cart-updated', refreshCart);
      window.removeEventListener('shopsphere:notifications-updated', refreshNotifications);
    };
  }, [user?.id, loadNotifications, loadCartCount]);

  const toggleNotifications = async () => {
    const next = !notificationOpen;
    setNotificationOpen(next);
    if (next) {
      setNotificationsLoading(true);
      await loadNotifications();
      setNotificationsLoading(false);
    }
  };

  const markNotificationRead = async (item) => {
    try {
      if (!item.readAt) await api.patch(`/notifications/${item.id}/read`);
      setNotifications((current) => current.map((entry) =>
        entry.id === item.id ? { ...entry, readAt: entry.readAt || new Date().toISOString() } : entry
      ));
      await loadNotifications();
    } catch {
      // Keep the item visible; it can be retried from the dropdown.
    }
    setNotificationOpen(false);
    if (item.targetUrl) navigate(item.targetUrl);
  };

  const markAllRead = async () => {
    try {
      await api.post('/notifications/read-all');
      await loadNotifications();
    } catch {
      // Keep current count if the request fails.
    }
  };

  const logout = async () => {
    try {
      await api.post('/auth/logout');
    } catch (error) {
      console.error('Logout request failed:', error);
    } finally {
      clearAuth();
      navigate('/');
    }
  };

  const badge = (count) => count > 0 && <span className="nav-count-badge">{countLabel(count)}</span>;
  const formatTime = (value) => {
    if (!value) return '';
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) return '';
    return date.toLocaleString([], { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' });
  };

  return (
    <header className="site-header">
      <div className="nav">
        <Link className="brand" to="/" onClick={closeMobileMenu} aria-label="ShopSphere home">
          <span className="mark">S</span><span className="brand-text">ShopSphere</span>
        </Link>

        <nav className="desktop-nav">
          <Link to="/products">Shop</Link>
          {user && !admin && <Link to="/orders">Orders</Link>}
          {user && !admin && <Link to="/support">Support</Link>}
          {admin && <>
            <Link to="/admin"><Package size={15} />Products{badge(unreadByType.PRODUCT_CREATED || 0)}</Link>
            <Link to="/admin/orders"><ShoppingBag size={15} />Orders{badge(unreadByType.ORDER_PLACED || 0)}</Link>
            <Link to="/admin/customers"><Users size={15} />Customers{badge(unreadByType.CUSTOMER_REGISTERED || 0)}</Link>
            <Link to="/admin/operations">Support & returns</Link>
          </>}
        </nav>

        <div className="desktop-actions">
          {user ? <>
            <div className="notification-wrap">
              <button type="button" className="nav-icon-button notification-trigger"
                onClick={toggleNotifications} aria-label={`Notifications, ${unreadCount} unread`}
                aria-expanded={notificationOpen} title="Notifications">
                <Bell size={18} />{badge(unreadCount)}
              </button>
              {notificationOpen && <>
                <button className="notification-dismiss" aria-label="Close notifications" onClick={() => setNotificationOpen(false)} />
                <section className="notification-panel" aria-label="Notifications">
                  <div className="notification-panel-head">
                    <div><strong>Notifications</strong><small>{unreadCount} unread</small></div>
                    <button type="button" className="notification-read-all" onClick={markAllRead} disabled={!unreadCount}>
                      <CheckCheck size={15} /> Mark all read
                    </button>
                  </div>
                  <div className="notification-list">
                    {notificationsLoading ? <p className="notification-empty">Loading notifications…</p> :
                      notifications.length === 0 ? <p className="notification-empty">You're all caught up. New updates will appear here.</p> :
                      notifications.map((item) => <button type="button" key={item.id}
                        className={`notification-item ${item.readAt ? '' : 'unread'}`}
                        onClick={() => markNotificationRead(item)}>
                        <span className="notification-dot" />
                        <span className="notification-copy"><strong>{item.title}</strong><span>{item.message}</span><small>{formatTime(item.createdAt)}</small></span>
                        <ArrowUpRight size={15} className="notification-open-icon" />
                      </button>)}
                  </div>
                </section>
              </>}
            </div>

            {!admin && <>
              <Link className="nav-icon-button" to="/wishlist" title="Wishlist" aria-label="Wishlist"><Heart size={18} /></Link>
              <Link className="nav-icon-button nav-cart-button" to="/cart" title="Cart" aria-label={`Cart, ${cartCount} items`}>
                <ShoppingBag size={18} />{badge(cartCount)}
              </Link>
            </>}

            <button type="button" className="nav-icon-button" onClick={() => setDark(!dark)}
              title={dark ? 'Switch to light mode' : 'Switch to dark mode'} aria-label="Toggle theme">
              {dark ? <Sun size={18} /> : <Moon size={18} />}
            </button>
            <button type="button" className="profile-button" onClick={goToProfile} title="Open profile">
              <UserRound size={16} /><span>{user.firstName}</span>
            </button>
            <button type="button" className="nav-icon-button" onClick={logout} title="Sign out" aria-label="Sign out"><LogOut size={18} /></button>
          </> : <>
            <Link className="signin-button" to="/login">Sign in</Link>
            <Link className="cta nav-cta" to="/register">Create account</Link>
          </>}
        </div>

        <button type="button" className="mobile-menu-button" onClick={() => setMobileOpen(!mobileOpen)}
          aria-label={mobileOpen ? 'Close navigation' : 'Open navigation'} aria-expanded={mobileOpen}>
          {mobileOpen ? <X size={22} /> : <Menu size={22} />}
        </button>
      </div>

      <div className={`mobile-menu ${mobileOpen ? 'open' : ''}`}>
        <nav className="mobile-nav">
          <Link to="/products" onClick={closeMobileMenu}><ShoppingBag size={17} />Shop</Link>
          {user && !admin && <>
            <Link to="/orders" onClick={closeMobileMenu}><Package size={17} />Orders</Link>
            <Link to="/wishlist" onClick={closeMobileMenu}><Heart size={17} />Wishlist</Link>
            <Link to="/cart" onClick={closeMobileMenu}><ShoppingBag size={17} />Cart{badge(cartCount)}</Link>
            <Link to="/support" onClick={closeMobileMenu}>Support</Link>
          </>}
          {admin && <>
            <Link to="/admin" onClick={closeMobileMenu}><Package size={17} />Products{badge(unreadByType.PRODUCT_CREATED || 0)}</Link>
            <Link to="/admin/orders" onClick={closeMobileMenu}><ShoppingBag size={17} />Orders{badge(unreadByType.ORDER_PLACED || 0)}</Link>
            <Link to="/admin/customers" onClick={closeMobileMenu}><Users size={17} />Customers{badge(unreadByType.CUSTOMER_REGISTERED || 0)}</Link>
            <Link to="/admin/operations" onClick={closeMobileMenu}>Support & returns</Link>
          </>}
          {user && <>
            <button type="button" className="mobile-action" onClick={() => { toggleNotifications(); }}><Bell size={17} />Notifications{badge(unreadCount)}</button>
            {notificationOpen && <div className="mobile-notification-panel">
              <div className="notification-panel-head">
                <div><strong>Notifications</strong><small>{unreadCount} unread</small></div>
                <button type="button" className="notification-read-all" onClick={markAllRead} disabled={!unreadCount}>Mark all read</button>
              </div>
              {notificationsLoading ? <p className="notification-empty">Loading notifications…</p> :
                notifications.length === 0 ? <p className="notification-empty">You're all caught up.</p> :
                notifications.map((item) => <button type="button" key={item.id}
                  className={`notification-item ${item.readAt ? '' : 'unread'}`}
                  onClick={() => markNotificationRead(item)}>
                  <span className="notification-dot" />
                  <span className="notification-copy"><strong>{item.title}</strong><span>{item.message}</span><small>{formatTime(item.createdAt)}</small></span>
                </button>)}
            </div>}
            <button type="button" className="mobile-action" onClick={goToProfile}><UserRound size={17} />{admin ? 'Admin Profile' : 'My Profile'}</button>
            <button type="button" className="mobile-action" onClick={() => { setDark(!dark); closeMobileMenu(); }}>{dark ? <Sun size={17} /> : <Moon size={17} />}{dark ? 'Light Mode' : 'Dark Mode'}</button>
            <button type="button" className="mobile-action mobile-logout" onClick={logout}><LogOut size={17} />Sign out</button>
          </>}
          {!user && <>
            <Link to="/login" onClick={closeMobileMenu}>Sign in</Link>
            <Link className="mobile-register" to="/register" onClick={closeMobileMenu}>Create account</Link>
          </>}
        </nav>
      </div>
    </header>
  );
}
