package com.winlator;

// 移植自 quan-xiao/winlator-plus（GPL-3.0，与原仓库同许可）：
// 用一个屏幕外的隐藏 EditText 承接 Android 输入法（IME）的文本提交，再以
// KeyEvent(ACTION_MULTIPLE) 转给 XServer 的 Keyboard → Wine，从而支持中文输入法。

import android.content.Context;
import android.graphics.Rect;
import android.os.Build;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.AttributeSet;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.AppCompatEditText;

public class ProxyEditView extends AppCompatEditText {

    private InputMethodManager mInputMethodManager;
    private XServerDisplayActivity mActivity;
    // 输入法（如搜狗预测模式）同步隐藏输入框文本时置位，这段时间的文本变化不转发给 Wine
    private boolean silentChanges = false;
    // 防止 handleKeyEvent → dispatchKeyEvent → 再次回调造成递归
    private boolean forwarding = false;
    // 本次文本变化开始前是否处于输入法组合态（组合态里的删除属于删拼音，不能当退格发给 Wine）
    private boolean deletingComposingText = false;

    public void setSilentChanges(boolean silent) {
        silentChanges = silent;
    }

    public ProxyEditView(Context context) {
        super(context);
        init(null);
    }

    public ProxyEditView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(attrs);
    }

    public ProxyEditView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(attrs);
    }

    private void init(AttributeSet attrs) {
        mActivity = (XServerDisplayActivity)getContext();

        setFocusable(true);
        setFocusableInTouchMode(true);
        setClickable(true);

        // 初始化输入法管理器
        mInputMethodManager = (InputMethodManager)
                getContext().getSystemService(Context.INPUT_METHOD_SERVICE);

        addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                deletingComposingText = hasComposingText();
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (silentChanges) return;

                if (count == 0) {
                    // 退格：隐藏框里少了 before 个字符，就往 Wine 发同样数量的 Backspace
                    // （输入法软键盘的退格只作用于自己的 EditText，上游没有任何转发）
                    if (before > 0 && !deletingComposingText && !hasComposingText()) {
                        for (int i = 0; i < before; i++) sendKeyCode(KeyEvent.KEYCODE_DEL);
                    }
                    return;
                }

                String text = s.subSequence(start, start + count).toString();
                if (text.equals("\n")) {
                    sendEnterKey();
                    return;
                }
                postDelayed(()-> {
                    if (ProxyEditView.this.hasComposingText()) {
                        return;
                    }
                    KeyEvent event = new KeyEvent(SystemClock.uptimeMillis(), text,-1, 0);
                    handleKeyEvent(event);
                }, 10);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }

    @Override
    public InputConnection onCreateInputConnection(@NonNull EditorInfo outAttrs) {
        return new ProxyConnectionWrapper(this, super.onCreateInputConnection(outAttrs), true);
    }

    private boolean hasComposingText() {
        Editable editable = this.getText();
        int composingStart = BaseInputConnection.getComposingSpanStart(editable);
        int composingEnd = BaseInputConnection.getComposingSpanEnd(editable);
        return (composingStart >= 0 && composingEnd > composingStart);
    }

    @Override
    protected void onFocusChanged(boolean gainFocus, int direction, Rect previouslyFocusedRect) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        if (gainFocus) {
            innerShowInputMethod();
        } else {
            hideInputMethod();
        }
    }

    public void showInputMethod(boolean restart) {
        if (!isFocused()) {
            requestFocus();
        }
        if (restart) {
            cleanInput();
        }
        innerShowInputMethod();
    }

    private void cleanInput() {
        setSilentChanges(true);
        try {
            if (this.length() > 0) {
                this.setText("");
            }
            this.setSelection(0);
            this.clearComposingText();
        }
        finally {
            setSilentChanges(false);
        }
    }

    private void innerShowInputMethod() {
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.Q) {
            postDelayed(() -> mInputMethodManager.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT), 500L);
        }
        else {
            mInputMethodManager.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    public void hideInputMethod() {
        if (mInputMethodManager != null && mInputMethodManager.isActive(this)) {
            mInputMethodManager.hideSoftInputFromWindow(getWindowToken(), 0);
        }
    }

    private boolean handleKeyEvent(KeyEvent event) {
        if (forwarding) return false;
        forwarding = true;
        try {
            return mActivity.dispatchKeyEvent(event);
        }
        finally {
            forwarding = false;
        }
    }

    private void sendKeyCode(int keyCode) {
        long now = SystemClock.uptimeMillis();
        handleKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        handleKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
    }

    private void sendEnterKey() {
        long eventTime = SystemClock.uptimeMillis();
        handleKeyEvent(
                new KeyEvent(eventTime, eventTime,
                        KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0, 0,
                        KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                        KeyEvent.FLAG_SOFT_KEYBOARD | KeyEvent.FLAG_KEEP_TOUCH_MODE
                                | KeyEvent.FLAG_EDITOR_ACTION));
        handleKeyEvent(
                new KeyEvent(SystemClock.uptimeMillis(), eventTime,
                        KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0, 0,
                        KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                        KeyEvent.FLAG_SOFT_KEYBOARD | KeyEvent.FLAG_KEEP_TOUCH_MODE
                                | KeyEvent.FLAG_EDITOR_ACTION));
    }

    private boolean performEditorAction(int actionCode) {
        if (actionCode == EditorInfo.IME_ACTION_NEXT) {
            View v = focusSearch(FOCUS_DOWN);
            if (v != null) {
                if (!v.requestFocus(FOCUS_DOWN)) {
                    throw new IllegalStateException("focus search returned a view "
                            + "that wasn't able to take focus!");
                }
            }
            return true;

        } else if (actionCode == EditorInfo.IME_ACTION_PREVIOUS) {
            View v = focusSearch(FOCUS_UP);
            if (v != null) {
                if (!v.requestFocus(FOCUS_UP)) {
                    throw new IllegalStateException("focus search returned a view "
                            + "that wasn't able to take focus!");
                }
            }
            return true;

        } else if (actionCode == EditorInfo.IME_ACTION_DONE) {
            hideInputMethod();
            return true;
        }

        sendEnterKey();
        return true;
    }

    @Override
    public boolean dispatchKeyEventPreIme(KeyEvent event) {
        boolean handled = super.dispatchKeyEventPreIme(event);
        if (event.isCtrlPressed()) {
            int keyCode = event.getKeyCode();
            if (keyCode >= KeyEvent.KEYCODE_A && keyCode <= KeyEvent.KEYCODE_Z) {
                handleKeyEvent(event);
                return true;
            }
        }
        return handled;
    }
}
