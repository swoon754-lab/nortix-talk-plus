package com.mnm.app;
/** Home-screen widget "Latest 4 chats": same as {@link ChatsWidget} but shows only the 4 most recent chats. */
public class ChatsWidget4 extends ChatsWidget {
  @Override int limit(){ return 4; }
}
