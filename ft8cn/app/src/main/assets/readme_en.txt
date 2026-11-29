Disclaimer

  FT8CN aims to learn how to decode, transmit FT8 signal for research purposes,
  which is not responsible for the consequences caused by the user's operation.
  Please comply with local laws and regulations when using FT8CN.
  Considering the performance and endurance limitations of the mobile phone,
  the processing of the signal adopts lightweight operations instead of deep decoding
  and other processing.
  Please click "FAQ" if you have good suggestions or questions.


Credits

  Original : BG7YOZ / N0BOY (FT8CN)
             https://github.com/N0BOY/FT8CN
             MIT License (see LICENSE)

  Korean translation and intermittent CQ feature : DS2YTO

  FT8/FT4 protocol : Steve Franke (K9AN), Bill Somerville (G4WJS), Joe Taylor (K1JT)

  The full list of original contributors is in readme.txt (Chinese original).


Korean edition changes

  0.93-kr1.1 (simple stable edition)
   1. The whole UI and help texts are translated into Korean on top of the original
      FT8CN 0.93. If the phone language is Korean the app follows it.
      (English and Chinese UI are included as well.)
   2. Intermittent CQ (periodic Auto CQ)
      In Settings > Intermittent CQ you can choose the period (5-60 minutes) and how many
      CQ transmissions to make at a time (1-5). The app sends CQ only a few times every
      period and listens in between, which suits a porch or portable setup where heat and
      battery life matter.
   3. ICOM IC-705 Wi-Fi (network) connection stability
      - Any previous session is closed cleanly and the app pauses briefly before connecting.
      - If the radio refuses the streams, the app asks again every 1.5 seconds (up to 6 times).
      - If CI-V works but the audio (waterfall) stays black, the audio stream is requested
        again on a new port, and if that still fails the app reconnects once by itself.
      - During an FT8 transmission (12.6-15 s) the radio lowers the received audio, which is
        normal: the app now ignores an audio gap while transmitting and for 15 s after it.
        (It used to close the connection by itself in mid-transmission.)
   4. Stable bottom-tab switching
      Decode, Call, Spectrum, Grid and Settings tabs are hidden and shown instead of being
      thrown away and rebuilt, so no white blank screen or leftover view appears and later
      switches are instant. Tab changes no longer pile up in the back stack.
   5. On a tablet in landscape the screen is split into three panes:
      spectrum/waterfall on the left, decode list at the top right and calling pane at the
      bottom right, with draggable dividers. The sizes are kept after a restart.

  Based on the original FT8CN 0.93 (2025-01-04).
