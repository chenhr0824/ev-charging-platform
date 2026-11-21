<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { RouterLink, RouterView, useRoute, useRouter } from 'vue-router'
import AppIcon from './components/AppIcon.vue'
import ToastHost from './components/ToastHost.vue'
import { actor, bootState, homeForActor, setBootState, signOut } from './session.js'
import { getCoupons } from './api/membership.js'
import { showToast } from './composables/useToast.js'
import { errorMessage } from './utils/apiError.js'
import { countUnseenCoupons } from './utils/couponSeen.js'
import { permissionLabel, roleLabel, roleMeta } from './utils/labels.js'

const route = useRoute()
const router = useRouter()
const navOpen = ref(false)
const searchOpen = ref(false)
const bellOpen = ref(false)
const searchQuery = ref('')
const searchInput = ref(null)
const couponCount = ref(0)
const signingOut = ref(false)
let couponRequest = 0

const isLogin = computed(() => route.name === 'login')
const permissions = computed(() => actor.value?.permissions ?? [])
const can = (permission) => permissions.value.includes(permission)
const homeTarget = computed(() => homeForActor(actor.value))

const actorRoles = computed(() => (actor.value?.roles ?? []).map((code) => ({
  code,
  label: roleLabel(code),
  tone: roleMeta[code]?.tone ?? 'b-neutral'
})))
const avatarText = computed(() => actorRoles.value[0]?.label?.slice(0, 1) ?? '访')
const accountName = computed(() => {
  if (!actor.value) return '未登录'
  return actor.value.memberUserId ? `会员 #${actor.value.memberUserId}` : `账号 #${actor.value.accountId}`
})
const accountSub = computed(() => {
  if (!actor.value) return '会话未建立'
  return actorRoles.value.map((role) => role.code).join(' · ') || 'NO ROLE'
})
const permissionSummary = computed(() => {
  const labels = permissions.value.map(permissionLabel)
  if (!labels.length) return '当前账号尚未分配业务权限。'
  if (labels.length <= 6) return labels.join('、')
  return `${labels.slice(0, 6).join('、')} 等 ${labels.length} 项`
})

const GROUP_ORDER = ['本人服务', '车队管理', '平台管理']
const navGroups = computed(() => {
  const byGroup = new Map()
  for (const record of router.getRoutes()) {
    const meta = record.meta ?? {}
    if (!meta.group || meta.nav === false || record.path.includes(':')) continue
    if (meta.permission && !can(meta.permission)) continue
    const item = {
      key: record.name,
      label: meta.navLabel ?? meta.title ?? String(record.name),
      icon: meta.icon ?? 'dashboard',
      to: { name: record.name },
      match: [record.name, ...(meta.navMatch ?? [])],
      order: meta.navOrder ?? 99
    }
    if (record.name === 'coupons') item.badge = couponCount.value
    if (!byGroup.has(meta.group)) byGroup.set(meta.group, [])
    byGroup.get(meta.group).push(item)
  }
  const names = [...byGroup.keys()]
  const ordered = [...GROUP_ORDER.filter((g) => byGroup.has(g)), ...names.filter((g) => !GROUP_ORDER.includes(g))]
  return ordered.map((label) => ({ label, items: byGroup.get(label).slice().sort((a, b) => a.order - b.order) }))
})

const navItems = computed(() => navGroups.value.flatMap((group) => group.items.map((item) => ({ ...item, group: group.label }))))
const searchResults = computed(() => {
  const query = searchQuery.value.trim().toLowerCase()
  if (!query) return navItems.value
  return navItems.value.filter((item) => `${item.label} ${item.group}`.toLowerCase().includes(query))
})

function isActive(item) {
  return item.match.includes(route.name)
}

function closeNav() {
  navOpen.value = false
}

function openSearch() {
  bellOpen.value = false
  searchOpen.value = true
  nextTick(() => searchInput.value?.focus())
}

function goSearch(item) {
  searchOpen.value = false
  searchQuery.value = ''
  navOpen.value = false
  router.push(item.to)
}

function onSearchKey(event) {
  if (event.key === 'Enter' && searchResults.value.length) {
    event.preventDefault()
    goSearch(searchResults.value[0])
  }
}

function retryBoot() {
  setBootState('loading')
  router.replace(`${window.location.pathname}${window.location.search}${window.location.hash}`)
}

async function loadCouponCount() {
  const request = ++couponRequest
  const accountId = actor.value?.accountId
  if (!can('membership:self')) {
    couponCount.value = 0
    return
  }
  try {
    const all = []
    let page = 1, total = 0
    do {
      const { data } = await getCoupons({ page, pageSize: 100 })
      const items = data.data?.items ?? []
      if (!items.length) break
      all.push(...items)
      total = data.data?.total ?? 0
      page += 1
    } while (all.length < total)
    if (request !== couponRequest || actor.value?.accountId !== accountId) return
    couponCount.value = countUnseenCoupons(accountId, all)
  } catch {
    if (request === couponRequest) couponCount.value = 0
  }
}

function onCouponsSeen(event) {
  if (String(actor.value?.accountId) === event.detail?.accountId) loadCouponCount()
}

async function exit() {
  if (signingOut.value) return
  signingOut.value = true
  try {
    await signOut()
    await router.replace({ name: 'login' })
  } catch (error) {
    showToast(`退出未完成：${errorMessage(error)}`)
  } finally {
    signingOut.value = false
  }
}

function onSessionExpired() {
  if (route.name === 'login') return
  searchOpen.value = false
  bellOpen.value = false
  navOpen.value = false
  router.replace({ name: 'login', query: { redirect: route.fullPath, expired: '1' } })
}

function onDocumentClick(event) {
  if (!(event.target instanceof Element)) return
  if (searchOpen.value && !event.target.closest('.search-wrap')) searchOpen.value = false
  if (bellOpen.value && !event.target.closest('.bell-wrap')) bellOpen.value = false
}

function onDocumentKeydown(event) {
  if (event.key !== 'Escape') return
  searchOpen.value = false
  bellOpen.value = false
  navOpen.value = false
}

watch(() => route.fullPath, () => {
  navOpen.value = false
  searchOpen.value = false
  bellOpen.value = false
  searchQuery.value = ''
})

watch(actor, loadCouponCount, { immediate: true })

onMounted(() => {
  window.addEventListener('ev:session-expired', onSessionExpired)
  window.addEventListener('ev:coupons-seen', onCouponsSeen)
  window.addEventListener('focus', loadCouponCount)
  document.addEventListener('click', onDocumentClick)
  document.addEventListener('keydown', onDocumentKeydown)
})

onBeforeUnmount(() => {
  window.removeEventListener('ev:session-expired', onSessionExpired)
  window.removeEventListener('ev:coupons-seen', onCouponsSeen)
  window.removeEventListener('focus', loadCouponCount)
  document.removeEventListener('click', onDocumentClick)
  document.removeEventListener('keydown', onDocumentKeydown)
})
</script>

<template>
  <div v-if="bootState !== 'ready'" class="boot-screen">
    <div>
      <span class="mark"><AppIcon name="bolt" :size="22" /></span>
      <p>{{ bootState === 'error' ? '无法恢复会话，请检查连接后重试。' : '正在恢复会话…' }}</p>
      <button v-if="bootState === 'error'" class="btn btn-primary" type="button" @click="retryBoot">重试</button>
    </div>
  </div>

  <RouterView v-else-if="isLogin" />

  <div v-else class="app">
    <aside id="app-rail" class="rail" :class="{ open: navOpen }" aria-label="主导航">
      <RouterLink class="wordmark" :to="homeTarget">
        <span class="mark"><AppIcon name="bolt" :size="22" /></span>
        <span>
          <span class="wm-name">充电桩运营服务平台</span>
          <span class="wm-sub">运营工作台</span>
        </span>
      </RouterLink>
      <nav>
        <div v-for="group in navGroups" :key="group.label" class="nav-group">
          <div class="nav-label">{{ group.label }}</div>
          <RouterLink v-for="item in group.items" :key="item.key" class="nav-item" :class="{ active: isActive(item) }"
            :to="item.to" :aria-current="isActive(item) ? 'page' : undefined" @click="closeNav">
            <AppIcon :name="item.icon" />
            <span>{{ item.label }}</span>
            <span v-if="item.badge" class="ct">{{ item.badge }}</span>
          </RouterLink>
        </div>
      </nav>
      <div class="rail-foot">
        <div class="rail-note">
          <AppIcon name="info" :size="14" />
          <span>演示环境 · 全部为虚构样例数据。</span>
        </div>
      </div>
    </aside>
    <div class="nav-scrim" :class="{ open: navOpen }" @click="closeNav" />

    <div class="main">
      <header class="top">
        <button class="icon-btn hamburger" type="button" aria-label="打开导航" aria-controls="app-rail"
          :aria-expanded="navOpen" @click="navOpen = !navOpen">
          <AppIcon name="menu" />
        </button>
        <div class="crumb">
          <span>{{ route.meta.module ?? route.meta.group ?? '平台' }}</span>
          <AppIcon name="chevronRight" :size="13" />
          <b>{{ route.meta.title ?? '控制台' }}</b>
        </div>
        <div class="top-grow" />

        <div v-if="actor" class="search-wrap">
          <div class="search">
            <AppIcon name="search" :size="16" />
            <input ref="searchInput" v-model="searchQuery" placeholder="搜索页面 / 功能" aria-label="快速跳转到页面"
              @focus="openSearch" @keydown="onSearchKey" />
          </div>
          <div v-if="searchOpen" class="popover search-popover">
            <div class="popover-title">快速跳转</div>
            <div class="search-results">
              <template v-if="searchResults.length">
                <button v-for="item in searchResults" :key="item.key" type="button" @click="goSearch(item)">
                  <span>{{ item.label }} <span class="mono">{{ item.group }}</span></span>
                  <AppIcon name="arrowRight" :size="14" />
                </button>
              </template>
              <p v-else class="no-match">没有匹配的页面。</p>
            </div>
          </div>
        </div>

        <div v-if="actor" class="bell-wrap">
          <button class="icon-btn bell" type="button" aria-label="会话与提醒" :aria-expanded="bellOpen"
            @click="bellOpen = !bellOpen; searchOpen = false">
            <AppIcon name="bell" />
          </button>
          <div v-if="bellOpen" class="popover">
            <div class="popover-title">会话与提醒</div>
            <div class="notif-list">
              <div class="notif-row">
                <AppIcon name="shield" />
                <div><b>会话由服务端管理</b>角色或授权变更后，后续请求按最新权限校验。</div>
              </div>
              <div class="notif-row">
                <AppIcon name="lock" />
                <div><b>当前权限 {{ permissions.length }} 项</b>{{ permissionSummary }}</div>
              </div>
              <div class="notif-row">
                <AppIcon name="info" />
                <div><b>演示环境</b>无真实收款，数据为隔离演示库中的虚构样例。</div>
              </div>
            </div>
          </div>
        </div>

        <div v-if="actor" class="acct" :title="`${accountName} · ${actorRoles.map((role) => role.label).join('、')}`">
          <div class="avatar">{{ avatarText }}</div>
          <div>
            <div class="acct-name">{{ accountName }}</div>
            <div class="acct-role">{{ accountSub }}</div>
          </div>
        </div>
        <RouterLink v-else class="btn btn-sm" :to="{ name: 'login' }">登录</RouterLink>

        <button v-if="actor" class="btn btn-sm" type="button" :disabled="signingOut" @click="exit">
          <AppIcon name="logout" :size="16" />{{ signingOut ? '退出中…' : '退出' }}
        </button>
      </header>

      <main class="content">
        <RouterView />
      </main>
    </div>
  </div>

  <ToastHost />
</template>
