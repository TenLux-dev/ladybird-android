#include "AndroidPictureInPictureWindow.h"

// JNI-доводка aspect ratio системного PiP Activity (file scope; определение в LadybirdActivity.cpp).
void update_picture_in_picture_params_for_engine(Gfx::IntSize);

namespace Ladybird {

AndroidPictureInPictureWindow::AndroidPictureInPictureWindow(Gfx::IntSize video_size)
    : m_size(move(video_size))
{
}

void AndroidPictureInPictureWindow::set_video_size(Gfx::IntSize video_size)
{
    m_size = move(video_size);
    // Системный PiP уже открыт: доводим aspect ratio (video_size_did_change страницы).
    update_picture_in_picture_params_for_engine(m_size);
}

}
