/*
 * EPUBium web shelf.
 *
 * The markup and the interaction are intentionally kept close to EPUBium Desktop
 * (htdocs/index.html): the same head bar, the same drawer sections, the same
 * book grid.  The only additions are the login page, the "已读完" state and the
 * right click menu that marks a book as finished.
 */
(function () {
    'use strict';

    function toast(text) {
        var bar = document.getElementById('snackbar');
        if (!bar) {
            return;
        }
        bar.textContent = text;
        bar.classList.remove('snackbar-anim');
        // force a reflow so the animation restarts on every message
        void bar.offsetWidth;
        bar.classList.add('snackbar-anim');
    }

    async function api(path, options) {
        var init = Object.assign({ credentials: 'same-origin' }, options || {});
        var response;
        try {
            response = await fetch(path, init);
        } catch (e) {
            return { code: -1, msg: '无法连接服务器', data: null };
        }
        var text = await response.text();
        var body = null;
        try {
            body = JSON.parse(text);
        } catch (e) {
            body = null;
        }
        if (body && typeof body === 'object' && typeof body.code === 'number') {
            return body;
        }
        return { code: response.status, msg: text, data: text };
    }

    Vue.createApp({
        data: function () {
            return {
                loggedIn: false,
                blocking: true,
                user: '',
                pass: '',
                loginBusy: false,
                loginError: '',
                title: '全部书籍',
                deviceName: '',
                books: [],
                folders: [],
                keyword: '',
                emptyText: '空空如也',
                currentFilter: 'all',
                currentFolder: null,
                drawerVisible: false,
                drawerOpen: false,
                menu: { show: false, x: 0, y: 0, book: null },
                longPressTimer: null,
                longPressed: false,
                touchPoint: { x: 0, y: 0 }
            };
        },
        mounted: function () {
            var self = this;
            this.bootstrap().then(function () {
                self.blocking = false;
            });
        },
        methods: {
            bootstrap: async function () {
                var me = await api('/api/me');
                if (me.code === 200) {
                    this.loggedIn = true;
                    await this.enterShelf();
                } else {
                    this.loggedIn = false;
                }
            },
            enterShelf: async function () {
                this.blocking = true;
                var dev = await api('/api/devname');
                this.deviceName = dev.code === 200 ? String(dev.data || '') : '';
                await this.loadFolders();
                await this.loadBooks('all', null, this.deviceName ? this.deviceName + ' 的书' : '全部书籍');
                this.blocking = false;
            },
            login: async function () {
                if (this.loginBusy) {
                    return;
                }
                this.loginBusy = true;
                this.loginError = '';
                var result = await api('/api/login', {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ username: this.user, password: this.pass })
                });
                this.loginBusy = false;
                if (result.code === 200) {
                    this.pass = '';
                    this.loggedIn = true;
                    await this.enterShelf();
                } else {
                    this.loginError = result.msg || '登录失败';
                }
            },
            logout: async function () {
                await api('/api/logout');
                this.loggedIn = false;
                this.books = [];
                this.folders = [];
                this.user = '';
                this.pass = '';
                this.loginError = '';
                this.closeDrawerNow();
            },
            loadFolders: async function () {
                var result = await api('/api/folders');
                if (result.code === 403 || result.code === 200) {
                    this.folders = result.code === 200 && Array.isArray(result.data) ? result.data : [];
                }
            },
            loadBooks: async function (filter, folder, title) {
                this.blocking = true;
                var url = '/api/books?filter=' + encodeURIComponent(filter);
                if (folder) {
                    url += '&folder=' + encodeURIComponent(folder);
                }
                var result = await api(url);
                this.blocking = false;
                if (result.code === 200) {
                    this.books = Array.isArray(result.data) ? result.data : [];
                    this.currentFilter = filter;
                    this.currentFolder = folder || null;
                    this.title = title;
                    this.setDocumentTitle(title);
                } else if (result.code === 403) {
                    this.loggedIn = false;
                    this.loginError = '登录已过期，请重新登录';
                } else {
                    toast(result.msg || '加载书架失败');
                }
            },
            loadAll: function () {
                var title = this.deviceName ? this.deviceName + ' 的书' : '全部书籍';
                this.closeDrawer();
                this.loadBooks('all', null, title);
            },
            loadCompleted: function () {
                this.closeDrawer();
                this.loadBooks('completed', null, '已读完');
            },
            loadFolder: function (folder) {
                this.closeDrawer();
                this.loadBooks('folder', folder.uuid, folder.name);
            },
            doSearch: function () {
                var q = (this.keyword || '').trim();
                if (!q) {
                    this.loadAll();
                    return;
                }
                this.search(q);
            },
            search: async function (q) {
                this.blocking = true;
                var result = await api('/api/books?filter=all&q=' + encodeURIComponent(q));
                this.blocking = false;
                if (result.code === 200) {
                    this.books = Array.isArray(result.data) ? result.data : [];
                    this.currentFilter = 'search';
                    this.currentFolder = null;
                    this.title = '搜索结果';
                    this.setDocumentTitle('搜索结果');
                } else if (result.code === 403) {
                    this.loggedIn = false;
                    this.loginError = '登录已过期，请重新登录';
                } else {
                    toast(result.msg || '搜索失败');
                }
            },
            setDocumentTitle: function (title) {
                document.title = title;
            },
            toggleDrawer: function () {
                var self = this;
                if (!this.drawerOpen) {
                    this.drawerVisible = true;
                    requestAnimationFrame(function () {
                        requestAnimationFrame(function () {
                            self.drawerOpen = true;
                        });
                    });
                } else {
                    this.closeDrawer();
                }
            },
            closeDrawer: function () {
                var self = this;
                if (!this.drawerOpen) {
                    return;
                }
                this.drawerOpen = false;
                setTimeout(function () {
                    if (!self.drawerOpen) {
                        self.drawerVisible = false;
                    }
                }, 320);
            },
            closeDrawerNow: function () {
                this.drawerOpen = false;
                this.drawerVisible = false;
            },
            onCardClick: function (event, book) {
                if (this.longPressed) {
                    this.longPressed = false;
                    event.preventDefault();
                    return;
                }
                // let the anchor navigate to /api/open/<uuid>
                this.closeMenu();
                void book;
            },
            openBook: function (book) {
                this.closeMenu();
                if (book && book.open) {
                    window.location.href = book.open;
                }
            },
            openMenu: function (event, book) {
                var self = this;
                this.menu.book = book;
                this.menu.show = true;
                var x = event.clientX || 0;
                var y = event.clientY || 0;
                this.menu.x = x;
                this.menu.y = y;
                // Keep a margin between the menu and the viewport edges (and the cursor).
                this.$nextTick(function () {
                    var el = self.$refs.ctxmenu;
                    if (!el) {
                        return;
                    }
                    var margin = 10;
                    var rect = el.getBoundingClientRect();
                    var maxX = window.innerWidth - rect.width - margin;
                    var maxY = window.innerHeight - rect.height - margin;
                    self.menu.x = Math.max(margin, Math.min(x, maxX));
                    self.menu.y = Math.max(margin, Math.min(y, maxY));
                });
            },
            closeMenu: function () {
                this.menu.show = false;
                this.menu.book = null;
            },
            toggleComplete: async function (book) {
                if (!book) {
                    return;
                }
                this.closeMenu();
                var completed = !book.completed;
                var result = await api('/api/complete', {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ uuid: book.uuid, completed: completed })
                });
                if (result.code === 200) {
                    book.completed = completed;
                    if (completed) {
                        toast('已标记为已读完');
                    } else {
                        toast('已取消已读完');
                    }
                    if (this.currentFilter === 'completed' && !completed) {
                        this.books = this.books.filter(function (item) {
                            return item.uuid !== book.uuid;
                        });
                    }
                } else if (result.code === 403) {
                    this.loggedIn = false;
                    this.loginError = '登录已过期，请重新登录';
                } else {
                    toast(result.msg || '操作失败');
                }
            },
            onTouchStart: function (event, book) {
                var self = this;
                this.longPressed = false;
                var touch = event.touches && event.touches[0];
                if (!touch) {
                    return;
                }
                this.touchPoint = { x: touch.clientX, y: touch.clientY };
                this.clearLongPress();
                this.longPressTimer = setTimeout(function () {
                    self.longPressTimer = null;
                    self.longPressed = true;
                    self.openMenu({ clientX: self.touchPoint.x, clientY: self.touchPoint.y }, book);
                    if (navigator.vibrate) {
                        navigator.vibrate(20);
                    }
                }, 550);
            },
            onTouchMove: function () {
                this.clearLongPress();
            },
            onTouchEnd: function () {
                this.clearLongPress();
            },
            clearLongPress: function () {
                if (this.longPressTimer !== null) {
                    clearTimeout(this.longPressTimer);
                    this.longPressTimer = null;
                }
            }
        }
    }).mount('#app');
})();
