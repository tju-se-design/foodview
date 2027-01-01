<script setup lang="ts">
import { onLaunch, onShow, onHide } from "@dcloudio/uni-app";
import { useAuthStore } from "@/stores/auth";

onLaunch(() => {
  // 应用启动即挂载全局 401 未认证处理器，确保直达任意子页面也能正常降级访客态
  useAuthStore();
});
onShow(() => {});
onHide(() => {});
</script>
<style>
@import "./styles/theme.css";
</style>
