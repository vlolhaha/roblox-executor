// roblox_body.S - gọi thân loadstring nội bộ của Roblox (sau capability check).
// Frame giả lập y hệt prologue @0x419e910 để nhảy thẳng vào @0x419ea70:
//   x19 = lua_State* L, x20 = global state, x23 = stack canary pointer,
//   x29 = sp + 0x160, [x29-8] = canary, source string ở stack index 1.
// Epilogue @0x419eb4c tự khôi phục callee-saved regs từ frame rồi ret về caller.
    .text
    .align 4
    .global robloxLoadstringBody
    .type robloxLoadstringBody, %function
robloxLoadstringBody:
    sub     sp, sp, #0x1a0
    stp     x29, x30, [sp, #0x160]
    stp     x28, x23, [sp, #0x170]
    stp     x22, x21, [sp, #0x180]
    stp     x20, x19, [sp, #0x190]
    str     x3, [sp, #0x158]
    mov     x19, x0
    mov     x20, x1
    mov     x23, x4
    add     x29, sp, #0x160
    br      x2
    .size robloxLoadstringBody, .-robloxLoadstringBody
