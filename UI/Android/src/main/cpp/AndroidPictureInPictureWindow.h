#pragma once

#include <LibWebView/PictureInPictureWindow.h>

namespace Ladybird {

// Android-сторона Picture-in-Picture: реального отдельного окна нет (в PiP уходит сама Activity),
// поэтому это заглушка, которая держит движок в уверенности, что окно открыто: размер и handle
// уходят в engine через PictureInPictureManager::open_window -> async_did_open_picture_in_picture_window,
// а в системный PiP Activity входит через JNI (enter/exit делает LadybirdActivity).
class AndroidPictureInPictureWindow final : public WebView::PictureInPictureWindow {
public:
    explicit AndroidPictureInPictureWindow(Gfx::IntSize video_size);

    virtual Gfx::IntSize size() const override { return m_size; }
    virtual String handle() const override { return "android-pip"_string; }
    virtual void hide() override { }
    virtual void set_video_size(Gfx::IntSize video_size) override;

private:
    Gfx::IntSize m_size;
};

}
